package dev.tsjava.runtime.ui;

import dev.tsjava.api.log.Logger;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.lang.reflect.InvocationTargetException;
import java.net.URL;
import java.net.URLClassLoader;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.Collections;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;

/**
 * Loads the optional Qt layer from {@code tsjava/lib/qt}:
 *
 * <ul>
 *   <li>{@code qtjambi.jar} + {@code qtjambi-native.jar} in a class loader that lives as long as the
 *       TeamSpeak process: native libraries can be loaded once per process, and the plugin may be
 *       stopped and started again by the user while the JVM keeps running;</li>
 *   <li>{@code tsjava-qt.jar} (our glue) in a fresh loader per runtime start that sees the runtime
 *       and QtJambi.</li>
 * </ul>
 *
 * QtJambi is pointed at the Qt libraries of the running client, so it wraps
 * the client's own QApplication instead of loading a second Qt.
 */
public final class QtLayer {

    /** System property key holding the process-wide QtJambi loader (an object, not a string). */
    private static final String LOADER_KEY = "tsjava.internal.qtjambi-loader";

    private QtLayer() {}

    /** The QtJambi class loader if the Qt layer was loaded in this process, for modules using {@code withQt}. */
    public static ClassLoader qtJambiLoader() {
        return System.getProperties().get(LOADER_KEY) instanceof ClassLoader cl ? cl : null;
    }

    /**
     * Returns the Qt provider, or the Swing fallback if the Qt layer is not installed or disabled.
     * QtJambi itself is initialized asynchronously by the provider; this does not block.
     */
    public static UiProvider load(Path baseDir, Logger logger) {
        Path qtLib = baseDir.resolve("lib").resolve("qt");
        if (!Boolean.parseBoolean(System.getProperty("tsjava.qt", "true"))) {
            return new SwingUiProvider("disabled with -Dtsjava.qt=false");
        }
        if (!Files.isRegularFile(qtLib.resolve("tsjava-qt.jar"))) {
            return new SwingUiProvider("Qt layer not installed");
        }
        SwingUiProvider fallback = new SwingUiProvider("Qt layer failed to start, see log");
        try {
            String exe = ProcessHandle.current().info().command().orElse(null);
            if (exe == null) {
                return new SwingUiProvider("cannot determine the TeamSpeak executable");
            }
            Path clientDir = Path.of(exe).getParent();
            ClassLoader qtJambi = qtJambiLoader();
            if (qtJambi == null) {
                Path nativeDir = extractNatives(qtLib.resolve("qtjambi-native.jar"), baseDir.resolve("cache").resolve("qtjambi"));
                // Qt itself comes from the client (already loaded); QtJambi's own libraries from our cache.
                System.setProperty("io.qt.library-path-override", clientDir + File.pathSeparator + nativeDir);
                System.setProperty("io.qt.no-native-deployment", "true");
                qtJambi = new URLClassLoader("qtjambi",
                        new URL[] {qtLib.resolve("qtjambi.jar").toUri().toURL(), qtLib.resolve("qtjambi-native.jar").toUri().toURL()},
                        ClassLoader.getPlatformClassLoader());
                System.getProperties().put(LOADER_KEY, qtJambi);
            }
            GlueLoader glue = new GlueLoader(qtLib.resolve("tsjava-qt.jar").toUri().toURL(), QtLayer.class.getClassLoader(), qtJambi);
            Object provider = glue.loadClass("dev.tsjava.qt.QtUiProvider")
                    .getMethod("create", Logger.class, SwingUiProvider.class, ClassLoader.class)
                    .invoke(null, logger, fallback, qtJambi);
            logger.info("Qt layer loaded (client Qt from {})", clientDir);
            return (UiProvider) provider;
        } catch (IOException | ReflectiveOperationException | LinkageError | RuntimeException e) {
            Throwable cause = e instanceof InvocationTargetException ite && ite.getCause() != null ? ite.getCause() : e;
            logger.error("Qt layer failed to load; using plain Swing windows", cause);
            return fallback;
        }
    }

    /** Unpacks the native libraries of a QtJambi native jar once per jar version; returns their directory. */
    static Path extractNatives(Path nativeJar, Path cacheRoot) throws IOException {
        String stamp = Long.toHexString(Files.size(nativeJar)) + "-" + Long.toHexString(Files.getLastModifiedTime(nativeJar).toMillis());
        Path target = cacheRoot.resolve(stamp);
        Path done = target.resolve(".complete");
        if (Files.exists(done)) {
            return target;
        }
        Files.createDirectories(target);
        try (ZipFile zip = new ZipFile(nativeJar.toFile())) {
            for (ZipEntry e : Collections.list(zip.entries())) {
                String name = e.getName();
                if (e.isDirectory() || !(name.startsWith("bin/") || name.startsWith("lib/"))) {
                    continue;
                }
                Path out = target.resolve(name.substring(name.indexOf('/') + 1)).normalize();
                if (!out.startsWith(target)) {
                    continue;
                }
                Files.createDirectories(out.getParent());
                try (InputStream in = zip.getInputStream(e)) {
                    Files.copy(in, out, StandardCopyOption.REPLACE_EXISTING);
                }
            }
        }
        Files.writeString(done, stamp);
        return target;
    }

    /** Glue classes: {@code io.qt.*} from the process-wide QtJambi loader, everything else from the runtime. */
    static final class GlueLoader extends URLClassLoader {
        static {
            registerAsParallelCapable();
        }

        private final ClassLoader qtJambi;

        GlueLoader(URL glueJar, ClassLoader runtime, ClassLoader qtJambi) {
            super("tsjava-qt", new URL[] {glueJar}, runtime);
            this.qtJambi = qtJambi;
        }

        @Override
        protected Class<?> loadClass(String name, boolean resolve) throws ClassNotFoundException {
            if (name.startsWith("io.qt.")) {
                return qtJambi.loadClass(name);
            }
            return super.loadClass(name, resolve);
        }
    }
}
