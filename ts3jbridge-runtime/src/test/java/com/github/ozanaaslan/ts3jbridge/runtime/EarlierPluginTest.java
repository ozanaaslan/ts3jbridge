package com.github.ozanaaslan.ts3jbridge.runtime;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.RandomAccessFile;
import java.nio.file.Files;
import java.nio.file.Path;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class EarlierPluginTest {

    private static void write(Path file, String text) throws Exception {
        Files.createDirectories(file.getParent());
        Files.writeString(file, text);
    }

    @Test
    void settingsAndScriptsComeAlongOnce(@TempDir Path plugins) throws Exception {
        Path old = plugins.resolve("tsjava");
        Path now = plugins.resolve("ts3jbridge");
        write(old.resolve("config/widgets.properties"), "a=1");
        write(old.resolve("config/effects/settings.json"), "{}");
        write(old.resolve("modules/mine.js"), "mine");
        write(old.resolve("modules/widgets.js"), "old");
        write(old.resolve("modules/video.jar"), "jar");
        write(now.resolve("modules/widgets.js"), "new");
        Path large = old.resolve("config/voice/model.bin");
        Files.createDirectories(large.getParent());
        try (RandomAccessFile f = new RandomAccessFile(large.toFile(), "rw")) {
            f.setLength(EarlierPlugin.LARGE);
        }

        assertTrue(EarlierPlugin.takeOver(now).startsWith("Took over 4 files"));
        assertEquals("a=1", Files.readString(now.resolve("config/widgets.properties")));
        assertEquals("{}", Files.readString(now.resolve("config/effects/settings.json")));
        assertEquals(EarlierPlugin.LARGE, Files.size(now.resolve("config/voice/model.bin")));
        assertEquals("mine", Files.readString(now.resolve("modules/mine.js")));
        assertEquals("new", Files.readString(now.resolve("modules/widgets.js")));
        assertFalse(Files.exists(now.resolve("modules/video.jar")));

        Files.writeString(now.resolve("config/widgets.properties"), "a=2");
        assertEquals("a=1", Files.readString(old.resolve("config/widgets.properties")));
        assertNull(EarlierPlugin.takeOver(now));
        assertEquals("a=2", Files.readString(now.resolve("config/widgets.properties")));
    }

    @Test
    void anInterruptedStartBeginsAgain(@TempDir Path plugins) throws Exception {
        write(plugins.resolve("tsjava/config/a.txt"), "whole");
        write(plugins.resolve("ts3jbridge/config.new/a.txt"), "wh");
        assertNotNull(EarlierPlugin.takeOver(plugins.resolve("ts3jbridge")));
        assertEquals("whole", Files.readString(plugins.resolve("ts3jbridge/config/a.txt")));
    }

    @Test
    void nothingWithoutTheEarlierPlugin(@TempDir Path plugins) {
        assertNull(EarlierPlugin.takeOver(plugins.resolve("ts3jbridge")));
        assertFalse(Files.exists(plugins.resolve("ts3jbridge")));
    }
}
