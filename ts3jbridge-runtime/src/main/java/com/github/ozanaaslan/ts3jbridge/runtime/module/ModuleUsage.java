package com.github.ozanaaslan.ts3jbridge.runtime.module;

import com.github.ozanaaslan.ts3jbridge.runtime.event.HandlerTime;
import java.lang.management.ManagementFactory;
import java.lang.management.ThreadMXBean;

/**
 * What a running module costs. Memory is missing: all modules share one heap, and Java does not tell whose an object is.
 *
 * @param takenAt      {@link System#nanoTime()} of this look
 * @param runningNanos since the module was enabled
 * @param startMillis  how long enabling it took
 * @param threads      threads the module started itself
 * @param threadNanos  processor time of these threads
 */
public record ModuleUsage(long takenAt, long runningNanos, long startMillis, HandlerTime.Sum events, HandlerTime.Sum sound, long failures,
                          int threads, long threadNanos) {

    static ModuleUsage of(ModuleClassLoader loader, HandlerTime time, long enabledAt, long startMillis) {
        ThreadGroup all = Thread.currentThread().getThreadGroup();
        while (all.getParent() != null) {
            all = all.getParent();
        }
        Thread[] running = new Thread[all.activeCount() + 50];
        int found = all.enumerate(running);
        ThreadMXBean clock = ManagementFactory.getThreadMXBean();
        boolean measured = clock.isThreadCpuTimeSupported() && clock.isThreadCpuTimeEnabled();
        int threads = 0;
        long nanos = 0;
        for (int i = 0; i < found; i++) {
            // Threads inherit this loader from the one that starts them, unless that is a thread of TeamSpeak.
            if (running[i].getContextClassLoader() == loader || running[i].getClass().getClassLoader() == loader) {
                threads++;
                nanos += measured ? Math.max(0, clock.getThreadCpuTime(running[i].threadId())) : 0;
            }
        }
        long now = System.nanoTime();
        return new ModuleUsage(now, now - enabledAt, startMillis, time.events(), time.sound(), time.failures(), threads, nanos);
    }

    /** Share of one processor core since an earlier look, 0.01 is one percent. */
    public double loadSince(ModuleUsage earlier) {
        long passed = takenAt - earlier.takenAt;
        long worked = events.nanos() - earlier.events.nanos() + sound.nanos() - earlier.sound.nanos()
                + Math.max(0, threadNanos - earlier.threadNanos); // less if a thread has ended
        return passed <= 0 ? 0 : Math.max(0, (double) worked / passed);
    }
}
