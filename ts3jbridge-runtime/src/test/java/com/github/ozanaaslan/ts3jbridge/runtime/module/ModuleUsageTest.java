package com.github.ozanaaslan.ts3jbridge.runtime.module;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.github.ozanaaslan.ts3jbridge.api.event.Event;
import com.github.ozanaaslan.ts3jbridge.api.event.HighFrequencyEvent;
import com.github.ozanaaslan.ts3jbridge.runtime.event.EventBusImpl;
import com.github.ozanaaslan.ts3jbridge.runtime.log.RuntimeLog;
import java.net.URL;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import org.junit.jupiter.api.Test;

class ModuleUsageTest {

    static class Quiet extends Event {
    }

    static class Loud extends Event implements HighFrequencyEvent {
    }

    @Test
    void handlersAreCountedForTheirModule() throws Exception {
        EventBusImpl bus = new EventBusImpl();
        var logger = RuntimeLog.inMemoryForTests().logger("t");
        bus.view("a", logger).subscribe(Quiet.class, e -> sleep(5));
        bus.view("a", logger).subscribe(Loud.class, e -> { });
        bus.view("b", logger).subscribe(Quiet.class, e -> {
            throw new IllegalStateException("on purpose");
        });
        for (int i = 0; i < 3; i++) {
            bus.post(new Quiet());
        }
        bus.post(new Loud());
        assertEquals(3, bus.time("a").events().calls());
        assertTrue(bus.time("a").events().nanos() >= 12_000_000L);
        assertTrue(bus.time("a").events().longest() >= 4_000_000L);
        assertEquals(1, bus.time("a").sound().calls());
        assertEquals(0, bus.time("a").failures());
        assertEquals(3, bus.time("b").failures());
        bus.removeOwner("a");
        assertEquals(0, bus.time("a").events().calls());
    }

    @Test
    void ownThreadsAreFound() throws Exception {
        EventBusImpl bus = new EventBusImpl();
        try (var loader = new ModuleClassLoader("t", new URL[0], getClass().getClassLoader(), null, List.of())) {
            ModuleUsage before = ModuleUsage.of(loader, bus.time("t"), System.nanoTime(), 1);
            assertEquals(0, before.threads());
            CountDownLatch busy = new CountDownLatch(1);
            CountDownLatch end = new CountDownLatch(1);
            Thread worker = new Thread(() -> {
                long until = System.nanoTime() + 200_000_000L;
                while (System.nanoTime() < until) {
                    Thread.onSpinWait();
                }
                busy.countDown();
                try {
                    end.await();
                } catch (InterruptedException e) {
                    // over
                }
            });
            worker.setContextClassLoader(loader);
            worker.start();
            busy.await();
            ModuleUsage after = ModuleUsage.of(loader, bus.time("t"), System.nanoTime(), 1);
            end.countDown();
            worker.join();
            assertEquals(1, after.threads());
            assertTrue(after.threadNanos() > 20_000_000L, "processor time " + after.threadNanos());
            assertTrue(after.loadSince(before) > 0.05);
        }
    }

    private static void sleep(long ms) {
        try {
            Thread.sleep(ms);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }
}
