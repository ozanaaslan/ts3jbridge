package dev.tsjava.runtime.log;

import dev.tsjava.api.log.Logger;
import dev.tsjava.runtime.internal.NativeBridge;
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

/**
 * Writes {@code logs/latest.log} (the previous run is kept as
 * {@code previous.log}) and forwards INFO and above to the TeamSpeak client
 * log.
 */
public final class RuntimeLog implements AutoCloseable {

    private static final DateTimeFormatter TIME = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss.SSS");

    private final boolean debug;
    private BufferedWriter writer;
    private volatile boolean forwardToNative = true;
    private StreamCapture capture;

    public RuntimeLog(Path logsDir, boolean debug) throws IOException {
        this.debug = debug;
        Path latest = logsDir.resolve("latest.log");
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

    public boolean isDebugEnabled() {
        return debug;
    }

    void write(String source, Logger.Level level, String message, Throwable error) {
        if (level == Logger.Level.DEBUG && !debug) {
            return;
        }
        String line = TIME.format(LocalDateTime.now()) + " [" + level + "] [" + source + "] " + message;
        synchronized (this) {
            if (writer != null) {
                try {
                    writer.write(line);
                    writer.newLine();
                    if (error != null) {
                        writer.write(stackTrace(error));
                    }
                    writer.flush();
                } catch (IOException ignored) {
                    // Nowhere left to report this.
                }
            }
        }
        if (forwardToNative && level != Logger.Level.DEBUG) {
            try {
                String text = error == null ? message : message + " (" + error + ")";
                NativeBridge.log(text, severity(level), source.startsWith("tsjava") ? source : "tsjava/" + source);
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
