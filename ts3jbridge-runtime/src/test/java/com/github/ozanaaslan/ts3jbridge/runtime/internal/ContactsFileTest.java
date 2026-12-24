package com.github.ozanaaslan.ts3jbridge.runtime.internal;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.github.ozanaaslan.ts3jbridge.api.client.Audience;
import com.github.ozanaaslan.ts3jbridge.api.client.Contacts.Relation;
import com.github.ozanaaslan.ts3jbridge.api.store.Store;
import com.github.ozanaaslan.ts3jbridge.runtime.log.RuntimeLog;
import java.io.IOException;
import java.lang.reflect.Proxy;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.util.Base64;
import java.util.HashMap;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** With an invented database: 60 people, by turns friend, blocked and neither, some with long notes. */
class ContactsFileTest {

    private static byte[] database() throws IOException {
        try (var in = ContactsFileTest.class.getResourceAsStream("/contacts/settings.db")) {
            return in.readAllBytes();
        }
    }

    private static String uid(int i) throws Exception {
        return Base64.getEncoder().encodeToString(MessageDigest.getInstance("SHA-1").digest(Integer.toString(i).getBytes()));
    }

    @Test
    void friendsAndBlockedPeople() throws Exception {
        Map<String, Relation> all = ContactsFile.read(database());
        assertEquals(40, all.size());
        for (int i = 0; i < 60; i++) {
            assertEquals(new Relation[] {Relation.FRIEND, Relation.BLOCKED, null}[i % 3], all.get(uid(i)), "person " + i);
        }
        assertTrue(SqliteTable.read(database(), "Identities").isEmpty());
    }

    @Test
    void damageIsAnErrorAndNothingElse() throws Exception {
        byte[] good = database();
        assertThrows(IOException.class, () -> ContactsFile.read(new byte[2000]));
        assertThrows(IOException.class, () -> ContactsFile.read(java.util.Arrays.copyOf(good, good.length / 2)));
        java.util.Random random = new java.util.Random(1);
        for (int n = 0; n < 500; n++) {
            byte[] bad = good.clone();
            for (int i = 0; i < 20; i++) {
                bad[100 + random.nextInt(bad.length - 100)] = (byte) random.nextInt();
            }
            try {
                ContactsFile.read(bad);
            } catch (IOException e) {
                // fine
            }
        }
    }

    @Test
    void aBlockedPersonStaysBlockedWhileTheFileCannotBeRead(@TempDir Path dir) throws Exception {
        Path f = dir.resolve("settings.db");
        ContactsFile c = new ContactsFile(() -> f, RuntimeLog.inMemoryForTests().logger("t"));
        assertEquals(Relation.NONE, c.of(uid(1)));
        Files.write(f, database());
        Thread.sleep(1050);
        assertEquals(Relation.BLOCKED, c.of(uid(1)));
        Files.write(f, new byte[3000]);
        Thread.sleep(1050);
        assertEquals(Relation.BLOCKED, c.of(uid(1)));
    }

    @Test
    void whoMayHaveIt() {
        Map<String, Object> values = new HashMap<>();
        Store store = (Store) Proxy.newProxyInstance(Store.class.getClassLoader(), new Class<?>[] {Store.class}, (p, m, a) -> switch (m.getName()) {
            case "get" -> values.getOrDefault(a[0], a[1]);
            case "set" -> values.put((String) a[0], a[1]);
            case "remove" -> values.remove(a[0]);
            default -> null;
        });
        Audience a = new Audience(id -> id.equals("f") ? Relation.FRIEND : id.equals("b") ? Relation.BLOCKED : Relation.NONE, store);
        assertTrue(a.allows("f") && a.allows("x"));
        assertFalse(a.allows("b"));
        a.setOnlyFriends(true);
        assertTrue(a.allows("f"));
        assertFalse(a.allows("x"));
        a.leaveOut("f", true);
        assertFalse(a.allows("f"));
        a.leaveOut("f", false);
        a.setOnlyFriends(false);
        assertTrue(a.allows("f") && a.allows("x"));
    }
}
