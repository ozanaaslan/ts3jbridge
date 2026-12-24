package com.github.ozanaaslan.ts3jbridge.runtime.module;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.github.ozanaaslan.ts3jbridge.api.log.Logger;
import com.github.ozanaaslan.ts3jbridge.runtime.log.RuntimeLog;
import java.nio.file.Files;
import java.nio.file.Path;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class LoggingTest {

    @TempDir
    Path folder;

    @Test
    void detailsAreKeptForOneModuleAndAfterARestart() throws Exception {
        try (RuntimeLog log = new RuntimeLog(folder, false)) {
            Logger a = log.logger("a");
            a.debug("one");
            log.setDetailed("a", true);
            assertTrue(a.isDetailed());
            a.debug("two");
            log.logger("b").debug("three");
        }
        String text = Files.readString(folder.resolve("latest.log"));
        assertFalse(text.contains("one"));
        assertTrue(text.contains("[DEBUG] [a] two"));
        assertFalse(text.contains("three"));
        try (RuntimeLog log = new RuntimeLog(folder, false)) {
            assertTrue(log.isDetailed("a"));
            log.setDetailed("a", false);
        }
        assertEquals("", Files.readString(folder.resolve("detailed.txt")).strip());
    }

    @Test
    void theLogDoesNotGrowForever() throws Exception {
        try (RuntimeLog log = new RuntimeLog(folder, false)) {
            Logger a = log.logger("a");
            String much = "x".repeat(1_000_000);
            for (int i = 0; i < 12; i++) {
                a.info("{} {}", i, much);
            }
        }
        assertTrue(Files.size(folder.resolve("latest.log")) < 3_000_000);
        assertTrue(Files.size(folder.resolve("earlier.log")) > 9_000_000);
    }

    @Test
    void changedSettingsAreLoggedButNoTexts() throws Exception {
        try (RuntimeLog log = new RuntimeLog(folder, false)) {
            Logger a = log.logger("a");
            TimersImpl timers = new TimersImpl("a", getClass().getClassLoader(), a);
            SettingsImpl s = new SettingsImpl(new JsonStore(folder.resolve("s.json"), a), timers, a);
            s.check("on", "On", false).set(true);
            s.text("word", "Word", "").set("secret");
            timers.close();
        }
        String text = Files.readString(folder.resolve("latest.log"));
        assertTrue(text.contains("Setting on: true"));
        assertTrue(text.contains("Setting word: changed"));
        assertFalse(text.contains("secret"));
    }
}
