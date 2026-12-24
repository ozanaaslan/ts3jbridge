package com.github.ozanaaslan.ts3jbridge.runtime;

import java.io.IOException;
import java.nio.file.FileAlreadyExistsException;
import java.nio.file.FileVisitResult;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.SimpleFileVisitor;
import java.nio.file.StandardCopyOption;
import java.nio.file.attribute.BasicFileAttributes;
import java.util.stream.Stream;

/**
 * This plugin was called "tsjava" before. At its first start it takes over the settings and scripts of that
 * plugin, which stay where they are. Java modules are left out: they were made for the old package names.
 */
final class EarlierPlugin {

    /** From this size on a file is linked: it needs no time and no space. Such files are models, which nobody rewrites. */
    static final long LARGE = 32L << 20;

    private EarlierPlugin() {
    }

    /** @return what happened, for the log, or null if there was nothing to take over */
    static String takeOver(Path baseDir) {
        Path old = baseDir.resolveSibling("tsjava");
        Path config = baseDir.resolve("config");
        if (Files.exists(config) || !Files.isDirectory(old.resolve("config"))) {
            return null;
        }
        Path unfinished = baseDir.resolve("config.new");
        int[] files = {0};
        try {
            copy(old.resolve("config"), unfinished, files);
            Path scripts = old.resolve("modules");
            if (Files.isDirectory(scripts)) {
                Files.createDirectories(baseDir.resolve("modules"));
                try (Stream<Path> all = Files.list(scripts)) {
                    for (Path script : all.filter(f -> f.toString().endsWith(".js")).toList()) {
                        Path to = baseDir.resolve("modules").resolve(script.getFileName().toString());
                        if (!Files.exists(to)) {
                            Files.copy(script, to);
                            files[0]++;
                        }
                    }
                }
            }
            Files.move(unfinished, config); // last, so that an interrupted start begins again
            return "Took over " + files[0] + " files (settings and scripts) from " + old + ". Java modules have to be installed again.";
        } catch (IOException e) {
            return "The settings of " + old + " could not be taken over: " + e;
        }
    }

    private static void copy(Path from, Path to, int[] files) throws IOException {
        Files.walkFileTree(from, new SimpleFileVisitor<>() {
            @Override
            public FileVisitResult preVisitDirectory(Path dir, BasicFileAttributes a) throws IOException {
                Files.createDirectories(to.resolve(from.relativize(dir).toString()));
                return FileVisitResult.CONTINUE;
            }

            @Override
            public FileVisitResult visitFile(Path file, BasicFileAttributes a) throws IOException {
                Path target = to.resolve(from.relativize(file).toString());
                files[0]++;
                if (a.size() >= LARGE) {
                    try {
                        Files.createLink(target, file);
                        return FileVisitResult.CONTINUE;
                    } catch (FileAlreadyExistsException e) {
                        return FileVisitResult.CONTINUE;
                    } catch (IOException | UnsupportedOperationException e) {
                        // this disk has no links
                    }
                }
                Files.copy(file, target, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.COPY_ATTRIBUTES);
                return FileVisitResult.CONTINUE;
            }
        });
    }
}
