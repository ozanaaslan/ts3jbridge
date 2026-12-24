package com.github.ozanaaslan.ts3jbridge.runtime.internal;

import com.github.ozanaaslan.ts3jbridge.api.client.Contacts;
import com.github.ozanaaslan.ts3jbridge.api.log.Logger;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Supplier;

/**
 * The contacts from TeamSpeak's settings.db; the client has no function for them. Only the table with the contacts is
 * looked at: the file also holds the user's identities. Read again when it has changed.
 */
final class ContactsFile implements Contacts {

    private static final long LOOK_EVERY = 1_000_000_000L;
    private static final long LARGEST = 64L << 20;

    private final Supplier<Path> file;
    private final Logger log;
    private Map<String, Relation> known = Map.of();
    private long looked;
    private String stamp = "";
    private boolean failed;

    ContactsFile(Supplier<Path> file, Logger log) {
        this.file = file;
        this.log = log;
        looked = System.nanoTime() - LOOK_EVERY;
    }

    @Override
    public synchronized Relation of(String uniqueId) {
        long now = System.nanoTime();
        if (now - looked >= LOOK_EVERY) {
            looked = now;
            look();
        }
        return known.getOrDefault(uniqueId, Relation.NONE);
    }

    private void look() {
        try {
            Path f = file.get();
            if (!Files.exists(f)) {
                return;
            }
            String s = Files.getLastModifiedTime(f) + " " + Files.size(f);
            Path journal = f.resolveSibling(f.getFileName() + "-journal");
            if (s.equals(stamp) || Files.exists(journal) && Files.size(journal) > 0) {
                return; // nothing new, or TeamSpeak is writing right now
            }
            if (Files.size(f) > LARGEST) {
                throw new IOException("settings.db is too large");
            }
            Map<String, Relation> fresh = read(Files.readAllBytes(f));
            if (!fresh.equals(known)) {
                log.info("Contacts: {} friend(s), {} blocked", fresh.values().stream().filter(r -> r == Relation.FRIEND).count(),
                        fresh.values().stream().filter(r -> r == Relation.BLOCKED).count());
            }
            known = fresh;
            stamp = s;
            failed = false;
        } catch (IOException | RuntimeException e) {
            if (!failed) { // what was known stays: somebody blocked must not get in because of this
                failed = true;
                log.warn("Cannot read the contacts now: {}", e.getMessage());
            }
        }
    }

    static Map<String, Relation> read(byte[] data) throws IOException {
        Map<String, Relation> all = new HashMap<>();
        List<Object[]> rows = SqliteTable.read(data, "Contacts");
        for (Object[] row : rows) {
            String text = row.length > 2 && row[2] instanceof String s ? s : "";
            Relation relation = Relation.NONE;
            String[] ids = {};
            for (String line : text.split("\\R")) {
                if (line.startsWith("Friend=")) {
                    relation = switch (line.substring(7).strip()) {
                        case "0" -> Relation.FRIEND;
                        case "1" -> Relation.BLOCKED;
                        default -> Relation.NONE;
                    };
                } else if (line.startsWith("IDS=")) {
                    ids = line.substring(4).split("[,;\\s]+");
                }
            }
            for (String id : ids) {
                if (relation != Relation.NONE && !id.isEmpty()) {
                    all.merge(id, relation, (a, b) -> a == Relation.BLOCKED ? a : b);
                }
            }
        }
        return Map.copyOf(all);
    }
}
