package dev.tsjava.api.log;

/**
 * Logger handed to every module. Messages end up in {@code tsjava/logs/latest.log}
 * and, from INFO upwards, in the TeamSpeak client log.
 *
 * <p>Messages support {@code {}} placeholders: {@code logger.info("Joined {}", name)}.
 * A trailing {@link Throwable} argument is logged with its stack trace.
 */
public interface Logger {

    enum Level {
        DEBUG,
        INFO,
        WARN,
        ERROR
    }

    void log(Level level, String message, Object... args);

    default void debug(String message, Object... args) {
        log(Level.DEBUG, message, args);
    }

    default void info(String message, Object... args) {
        log(Level.INFO, message, args);
    }

    default void warn(String message, Object... args) {
        log(Level.WARN, message, args);
    }

    default void error(String message, Object... args) {
        log(Level.ERROR, message, args);
    }

    String name();
}
