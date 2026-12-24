package com.github.ozanaaslan.ts3jbridge.runtime.event;

import java.util.concurrent.atomic.LongAccumulator;
import java.util.concurrent.atomic.LongAdder;

/** How long the event handlers of one module took so far. Counting has to be cheap: sound comes 50 times a second for each voice. */
public final class HandlerTime {

    /** Calls, their time together and the longest one. */
    public record Sum(long calls, long nanos, long longest) {
        public static final Sum NONE = new Sum(0, 0, 0);
    }

    static final class Counter {
        private final LongAdder calls = new LongAdder();
        private final LongAdder nanos = new LongAdder();
        private final LongAccumulator longest = new LongAccumulator(Math::max, 0);

        void add(long took) {
            calls.increment();
            nanos.add(took);
            longest.accumulate(took);
        }

        Sum sum() {
            return new Sum(calls.sum(), nanos.sum(), longest.get());
        }
    }

    final Counter events = new Counter();
    final Counter sound = new Counter();
    final LongAdder failures = new LongAdder();

    public Sum events() {
        return events.sum();
    }

    /** Effects and everything else that works on blocks of sound. */
    public Sum sound() {
        return sound.sum();
    }

    public long failures() {
        return failures.sum();
    }
}
