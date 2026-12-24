package com.github.ozanaaslan.ts3jbridge.runtime.module;

import com.github.ozanaaslan.ts3jbridge.api.event.Subscription;
import com.github.ozanaaslan.ts3jbridge.api.log.Logger;
import com.github.ozanaaslan.ts3jbridge.api.time.Timers;
import java.util.concurrent.Future;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.ScheduledThreadPoolExecutor;
import java.util.concurrent.TimeUnit;

/** The module's own thread; it only starts when something is scheduled. */
final class TimersImpl implements Timers {

    private final Logger logger;
    private final ScheduledThreadPoolExecutor thread;

    TimersImpl(String moduleId, ClassLoader loader, Logger logger) {
        this.logger = logger;
        this.thread = new ScheduledThreadPoolExecutor(1, r -> {
            Thread t = new Thread(r, "timer:" + moduleId);
            t.setDaemon(true);
            t.setContextClassLoader(loader);
            return t;
        });
        thread.setRemoveOnCancelPolicy(true);
    }

    @Override
    public Subscription after(double seconds, Runnable action) {
        return handle(thread.schedule(safe(action), millis(seconds, 0), TimeUnit.MILLISECONDS));
    }

    @Override
    public Subscription every(double seconds, Runnable action) {
        long ms = millis(seconds, 50);
        return handle(thread.scheduleWithFixedDelay(safe(action), ms, ms, TimeUnit.MILLISECONDS));
    }

    void soon(Runnable action) {
        try {
            thread.execute(safe(action));
        } catch (RejectedExecutionException e) {
            // the module is being stopped
        }
    }

    void close() {
        thread.shutdownNow();
    }

    private static long millis(double seconds, long min) {
        if (!(seconds >= 0)) {
            throw new IllegalArgumentException("Seconds must not be negative");
        }
        return Math.max(min, Math.round(seconds * 1000));
    }

    private static Subscription handle(Future<?> f) {
        return () -> f.cancel(false);
    }

    /** An exception would silently end a repeating timer. */
    private Runnable safe(Runnable action) {
        return () -> {
            try {
                action.run();
            } catch (RuntimeException | Error e) {
                logger.error("Timer failed", e);
            }
        };
    }
}
