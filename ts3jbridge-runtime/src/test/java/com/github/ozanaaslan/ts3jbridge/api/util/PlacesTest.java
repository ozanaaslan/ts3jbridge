package com.github.ozanaaslan.ts3jbridge.api.util;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

import java.nio.file.Files;
import java.nio.file.Path;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class PlacesTest {

    @Test
    void downloadsInTheUsersLanguage(@TempDir Path home) throws Exception {
        Path file = home.resolve("user-dirs.dirs");
        assertNull(Places.downloads(file, home));
        Files.writeString(file, "# comment\nXDG_DESKTOP_DIR=\"$HOME/Schreibtisch\"\nXDG_DOWNLOAD_DIR=\"$HOME/Telechargements\"\n");
        assertEquals(home.resolve("Telechargements"), Places.downloads(file, home));
        Files.writeString(file, "XDG_DOWNLOAD_DIR=\"$HOME/\"\n");
        assertNull(Places.downloads(file, home));
    }
}
