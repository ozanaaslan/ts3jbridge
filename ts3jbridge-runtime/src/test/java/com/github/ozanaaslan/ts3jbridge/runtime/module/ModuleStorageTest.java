package com.github.ozanaaslan.ts3jbridge.runtime.module;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.github.ozanaaslan.ts3jbridge.api.log.Logger;
import com.github.ozanaaslan.ts3jbridge.api.settings.Setting;
import com.github.ozanaaslan.ts3jbridge.runtime.log.RuntimeLog;
import com.github.ozanaaslan.ts3jbridge.runtime.util.MiniJson;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class ModuleStorageTest {

    @TempDir
    Path folder;

    private final Logger logger = RuntimeLog.inMemoryForTests().logger("t");

    private JsonStore store() {
        return new JsonStore(folder.resolve("sub/store.json"), logger);
    }

    @Test
    void storeSurvivesARestart() {
        JsonStore s = store();
        assertEquals("none", s.get("name", "none"));
        s.set("name", "Änna \"x\"\n\\ 🎲");
        s.set("count", 3);
        s.set("half", 0.5);
        s.set("on", true);
        List<String> list = new ArrayList<>(List.of("a", "b"));
        s.set("list", list);
        list.add("later");
        s.set("map", Map.of("k", List.of()));
        s.remove("on");
        JsonStore again = store();
        assertEquals("Änna \"x\"\n\\ 🎲", again.get("name", ""));
        assertEquals(3, again.get("count", 0));
        assertEquals(0.5, again.get("half", 0.0));
        assertFalse(again.get("on", false));
        assertEquals(List.of("a", "b"), again.get("list", List.of()));
        assertEquals(7, again.get("name", 7), "another type counts as missing");
        assertEquals(java.util.Set.of("name", "count", "half", "list", "map"), again.keys());
        assertThrows(IllegalArgumentException.class, () -> again.set("bad", new Object()));
        assertThrows(IllegalArgumentException.class, () -> again.set("bad", Double.NaN));
        assertFalse(again.keys().contains("bad"));
    }

    @Test
    void brokenFilesAreKept() throws Exception {
        Files.createDirectories(folder.resolve("sub"));
        Files.writeString(folder.resolve("sub/store.json"), "{ \"a\": 1, oops");
        JsonStore s = store();
        assertEquals(0, s.get("a", 0));
        s.set("b", 2);
        assertEquals("{ \"a\": 1, oops", Files.readString(folder.resolve("sub/store.json.broken")));
        assertEquals(Map.of("b", 2L), MiniJson.parse(Files.readString(folder.resolve("sub/store.json"))));
    }

    @Test
    void settingsCheckAndRememberValues() throws Exception {
        SettingsImpl s = TestSettings.in(folder);
        BlockingQueue<Object> changes = new LinkedBlockingQueue<>();
        Setting<Integer> size = s.number("size", "Size", 5, 1, 9).onChange(changes::add);
        Setting<String> color = s.choice("color", "Color", "red", "red", "blue");
        Setting<Boolean> on = s.check("on", "On", true);
        int version = s.version();
        size.set(7);
        assertTrue(s.version() > version);
        assertEquals(7, changes.poll(5, TimeUnit.SECONDS));
        size.set(7);
        assertThrows(IllegalArgumentException.class, () -> size.set(10));
        assertThrows(IllegalArgumentException.class, () -> color.set("green"));
        on.set(false);
        assertThrows(IllegalArgumentException.class, () -> s.text("on", "Twice", ""));
        assertThrows(IllegalArgumentException.class, () -> s.choice("x", "X", "a", "b"));
        assertNull(changes.poll(50, TimeUnit.MILLISECONDS), "the same value again is no change");

        SettingsImpl next = TestSettings.in(folder);
        assertEquals(7, next.number("size", "Size", 5, 1, 9).get());
        assertFalse(next.check("on", "On", true).get());
        assertEquals(2, TestSettings.in(folder).number("size", "Size", 2, 1, 3).get(), "no longer allowed, so the first value");
    }

    @Test
    void timersGoOnAfterErrorsAndEndWithTheModule() throws Exception {
        TimersImpl t = new TimersImpl("t", getClass().getClassLoader(), logger);
        BlockingQueue<String> out = new LinkedBlockingQueue<>();
        t.every(0.05, () -> {
            out.add(Thread.currentThread().getName());
            throw new IllegalStateException("on purpose");
        });
        t.after(0.05, () -> out.add("cancelled")).unsubscribe();
        for (int i = 0; i < 3; i++) {
            assertEquals("timer:t", out.poll(5, TimeUnit.SECONDS));
        }
        t.close();
        Thread.sleep(100);
        out.clear();
        assertNull(out.poll(200, TimeUnit.MILLISECONDS));
        assertThrows(IllegalArgumentException.class, () -> t.after(-1, () -> {}));
    }
}
