package com.github.ozanaaslan.ts3jbridge.api.util;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

/** Where things are on this computer, also if TeamSpeak runs as a Flatpak. */
public final class Places {

    private static final boolean FLATPAK = Files.exists(Path.of("/.flatpak-info"));

    private Places() {}

    /**
     * Whether TeamSpeak runs in the sandbox of Flatpak. Modules then only see their own folders and the
     * downloads, no cameras, and other programs only through the portals of the desktop.
     */
    public static boolean isFlatpak() {
        return FLATPAK;
    }

    /** The user's folder for downloads. Many desktops for Linux name it in the user's language. */
    public static Path downloads() {
        Path home = Path.of(System.getProperty("user.home"));
        if (System.getProperty("os.name", "").startsWith("Linux")) {
            String config = System.getenv("XDG_CONFIG_HOME");
            for (Path folder : config == null || config.isBlank() ? List.of(home.resolve(".config")) : List.of(Path.of(config), home.resolve(".config"))) {
                Path found = downloads(folder.resolve("user-dirs.dirs"), home);
                if (found != null) {
                    return found;
                }
            }
        }
        return home.resolve("Downloads");
    }

    static Path downloads(Path file, Path home) {
        try {
            if (Files.isRegularFile(file)) {
                for (String line : Files.readAllLines(file)) {
                    String s = line.strip();
                    if (s.startsWith("XDG_DOWNLOAD_DIR=\"") && s.endsWith("\"") && s.length() > 19) {
                        Path p = Path.of(s.substring(18, s.length() - 1).replace("$HOME", home.toString()));
                        return p.isAbsolute() && !p.equals(home) ? p : null; // the home itself means: there is none
                    }
                }
            }
        } catch (IOException | RuntimeException e) {
            // the usual one, then
        }
        return null;
    }

    /** False if what is written there is gone when TeamSpeak ends, because the Flatpak may not use this folder. */
    public static boolean keeps(Path folder) {
        if (!FLATPAK) {
            return true;
        }
        Path p = folder.toAbsolutePath();
        while (p != null && !Files.exists(p)) {
            p = p.getParent();
        }
        try {
            return p != null && !Files.getFileStore(p).type().equals("tmpfs");
        } catch (IOException e) {
            return false;
        }
    }
}
