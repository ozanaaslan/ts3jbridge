package com.github.ozanaaslan.ts3jbridge.qt;

import io.qt.core.QCoreApplication;
import io.qt.core.QMetaObject;
import io.qt.core.QObject;
import io.qt.core.Qt;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;

/**
 * Posting work to TeamSpeak's UI thread from any thread.
 *
 * <p>Delays use a Java scheduler, never {@code QTimer.singleShot} with a Java lambda: inside
 * TeamSpeak that crashes the client when the timer fires (QtJambi lambda handling across our
 * class loaders). {@code QMetaObject.invokeMethod} is the one path used to enter the UI thread.
 */
final class QtThread {

    private static final ScheduledExecutorService TIMER = Executors.newSingleThreadScheduledExecutor(r -> {
        Thread t = new Thread(r, "ts3jbridge-qt-timer");
        t.setDaemon(true);
        return t;
    });

    private static volatile boolean closed;

    private QtThread() {}

    /** Runs {@code r} on the UI thread later; skipped if {@code context} is gone by then. */
    static void post(QObject context, Runnable r) {
        if (closed) {
            return;
        }
        QCoreApplication app = QCoreApplication.instance();
        if (app == null) {
            return;
        }
        QMetaObject.invokeMethod(app, () -> {
            if (!closed && (context == null || !context.isDisposed())) {
                r.run();
            }
        }, Qt.ConnectionType.QueuedConnection);
    }

    /** Runs {@code r} on the UI thread after {@code delayMs}. */
    static void later(int delayMs, QObject context, Runnable r) {
        if (!closed) {
            TIMER.schedule(() -> post(context, r), delayMs, TimeUnit.MILLISECONDS);
        }
    }

    /** Called when the plugin stops: nothing posted afterwards runs (its classes are being unloaded). */
    static void close() {
        closed = true;
        TIMER.shutdownNow();
    }
}
