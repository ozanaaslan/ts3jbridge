package com.github.ozanaaslan.ts3jbridge.runtime.module;

import com.github.ozanaaslan.ts3jbridge.api.log.Logger;
import com.github.ozanaaslan.ts3jbridge.api.store.Store;
import com.github.ozanaaslan.ts3jbridge.runtime.util.MiniJson;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** A JSON object in a file, read on first use. */
final class JsonStore implements Store {

    private final Path file;
    private final Logger logger;
    private Map<String, Object> values; // guarded by this

    JsonStore(Path file, Logger logger) {
        this.file = file;
        this.logger = logger;
    }

    @SuppressWarnings("unchecked")
    private Map<String, Object> values() {
        if (values == null) {
            values = new LinkedHashMap<>();
            if (Files.exists(file)) {
                try {
                    values = (Map<String, Object>) MiniJson.parse(Files.readString(file));
                } catch (IOException e) {
                    values = null;
                    throw new UncheckedIOException("Could not read " + file, e);
                } catch (IllegalArgumentException | ClassCastException e) {
                    // Keep what the user may have edited by hand; the next save would overwrite it.
                    Path broken = file.resolveSibling(file.getFileName() + ".broken");
                    logger.warn("{} is not valid and starts empty; the old content is kept in {}: {}", file.getFileName(), broken.getFileName(), e.getMessage());
                    try {
                        Files.copy(file, broken, StandardCopyOption.REPLACE_EXISTING);
                    } catch (IOException e2) {
                        values = null;
                        throw new UncheckedIOException("Could not keep a copy of " + file, e2);
                    }
                }
            }
        }
        return values;
    }

    synchronized Object value(String key) {
        return values().get(key);
    }

    @Override
    public String get(String key, String fallback) {
        return value(key) instanceof String s ? s : fallback;
    }

    @Override
    public int get(String key, int fallback) {
        return value(key) instanceof Number n ? n.intValue() : fallback;
    }

    @Override
    public double get(String key, double fallback) {
        return value(key) instanceof Number n ? n.doubleValue() : fallback;
    }

    @Override
    public boolean get(String key, boolean fallback) {
        return value(key) instanceof Boolean b ? b : fallback;
    }

    @Override
    public List<String> get(String key, List<String> fallback) {
        return value(key) instanceof List<?> l ? l.stream().map(String::valueOf).toList() : fallback;
    }

    @Override
    public synchronized void set(String key, Object value) {
        Object copy = MiniJson.parse(MiniJson.write(value)); // later changes to a list must not get in; also checks the types
        values().put(key, copy);
        save();
    }

    @Override
    public synchronized void remove(String key) {
        if (values().containsKey(key)) {
            values().remove(key);
            save();
        }
    }

    @Override
    public synchronized Set<String> keys() {
        return Set.copyOf(values().keySet());
    }

    private void save() {
        try {
            Files.createDirectories(file.getParent());
            Path temp = file.resolveSibling(file.getFileName() + ".tmp");
            Files.writeString(temp, MiniJson.write(values));
            Files.move(temp, file, StandardCopyOption.REPLACE_EXISTING);
        } catch (IOException e) {
            throw new UncheckedIOException("Could not save " + file, e);
        }
    }
}
