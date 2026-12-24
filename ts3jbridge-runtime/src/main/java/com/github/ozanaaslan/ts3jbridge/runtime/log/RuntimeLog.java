package com.github.ozanaaslan.ts3jbridge.runtime.log;

import com.github.ozanaaslan.ts3jbridge.api.log.Logger;
import com.github.ozanaaslan.ts3jbridge.runtime.internal.NativeBridge;
import java.io.BufferedWriter;
import java.io.IOException;
import java.io.PrintWriter;
import java.io.StringWriter;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.StandardOpenOption;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.Set;
import java.util.TreeSet;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Writes {@code logs/latest.log} (the previous run is kept as
 * {@code previous.log}) and forwards INFO and above to the TeamSpeak client
 * log.
 */
public final class RuntimeLog implements AutoCloseable {

    private static final DateTimeFormatter TIME = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss.SSS");

    /** Then the log goes on in a new file, and this part is kept as {@code earlier.log}. */
    static final long LARGEST = 10_000_000;

    private final boolean debug;
    /** Whose DEBUG messages are kept. */
    private final Set<String> detailed = ConcurrentHashMap.newKeySet();
    private Path latest;
    private Path choice;
    private long written;
    private BufferedWriter writer;
    private volatile boolean forwardToNative = true;
    private StreamCapture capture;

    public RuntimeLog(Path logsDir, boolean debug) throws IOException {
        this.debug = debug;
        latest = logsDir.resolve("latest.log");
        choice = logsDir.resolve("detailed.txt");
        if (Files.exists(choice)) {
            Files.readAllLines(choice, StandardCharsets.UTF_8).stream().map(String::strip).filter(l -> !l.isEmpty()).forEach(detailed::add);
        }
        Files.deleteIfExists(logsDir.resolve("earlier.log"));
        if (Files.exists(latest)) {
            Files.move(latest, logsDir.resolve("previous.log"), StandardCopyOption.REPLACE_EXISTING);
        }
        this.writer = Files.newBufferedWriter(latest, StandardCharsets.UTF_8, StandardOpenOption.CREATE, StandardOpenOption.APPEND);
        this.capture = new StreamCapture(logger("stdout"), logger("stderr"));
    }

    /** For tests: no file, no native forwarding. */
    public static RuntimeLog inMemoryForTests() {
        return new RuntimeLog();
    }

    private RuntimeLog() {
        this.debug = true;
        this.forwardToNative = false;
    }

    public Logger logger(String name) {
        return new SimpleLogger(this, name);
    }

    public boolean isDetailed(String source) {
        return debug || detailed.contains(source);
    }

    /** Keeps DEBUG messages of this module too, also after a restart. */
    public synchronized void setDetailed(String source, boolean on) {
        if (on ? !detailed.add(source) : !detailed.remove(source)) {
            return;
        }
        write(source, Logger.Level.INFO, on ? "Detailed log on" : "Detailed log off", null);
        if (choice != null) {
            try {
                Files.write(choice, new TreeSet<>(detailed), StandardCharsets.UTF_8);
            } catch (IOException e) {
                write("ts3jbridge", Logger.Level.WARN, "Could not remember whose log is detailed", e);
            }
        }
    }

    private void goOn() throws IOException {
        writer.close();
        writer = null; // if the rest fails
        Files.move(latest, latest.resolveSibling("earlier.log"), StandardCopyOption.REPLACE_EXISTING);
        written = 0;
        writer = Files.newBufferedWriter(latest, StandardCharsets.UTF_8, StandardOpenOption.CREATE, StandardOpenOption.APPEND);
    }

    void write(String source, Logger.Level level, String message, Throwable error) {
        if (level == Logger.Level.DEBUG && !isDetailed(source)) {
            return;
        }
        String line = TIME.format(LocalDateTime.now()) + " [" + level + "] [" + source + "] " + message;
        synchronized (this) {
            if (writer != null) {
                try {
                    writer.write(line);
                    writer.newLine();
                    written += line.length() + 2;
                    if (error != null) {
                        String trace = stackTrace(error);
                        writer.write(trace);
                        written += trace.length();
                    }
                    writer.flush();
                    if (written > LARGEST) {
                        goOn();
                    }
                } catch (IOException ignored) {
                    // Nowhere left to report this.
                }
            }
        }
        if (forwardToNative && level != Logger.Level.DEBUG) {
            try {
                String text = error == null ? message : message + " (" + error + ")";
                NativeBridge.log(text, severity(level), source.startsWith("ts3jbridge") ? source : "ts3jbridge/" + source);
            } catch (LinkageError e) {
                // Natives not bound (plugin unloading or running outside TeamSpeak).
                forwardToNative = false;
            }
        }
    }

    private static int severity(Logger.Level level) {
        return switch (level) {
            case DEBUG -> NativeBridge.LOG_DEBUG;
            case INFO -> NativeBridge.LOG_INFO;
            case WARN -> NativeBridge.LOG_WARNING;
            case ERROR -> NativeBridge.LOG_ERROR;
        };
    }

    private static String stackTrace(Throwable t) {
        StringWriter sw = new StringWriter();
        t.printStackTrace(new PrintWriter(sw));
        return sw.toString();
    }

    @Override
    public synchronized void close() {
        if (capture != null) {
            capture.restore();
            capture = null;
        }
        forwardToNative = false;
        if (writer != null) {
            try {
                writer.close();
            } catch (IOException ignored) {
                // closing anyway
            }
            writer = null;
        }
    }
}
