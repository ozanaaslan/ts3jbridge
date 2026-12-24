package com.github.ozanaaslan.ts3jbridge.runtime.manager;

import static org.junit.jupiter.api.Assertions.assertEquals;

import com.github.ozanaaslan.ts3jbridge.runtime.event.HandlerTime;
import org.junit.jupiter.api.Test;

class UsageTextTest {

    @Test
    void numbersInWords() {
        assertEquals("0 %", UsageText.percent(0));
        assertEquals("less than 0.1 %", UsageText.percent(0.0004));
        assertEquals("2.5 %", UsageText.percent(0.025));
        assertEquals("140 %", UsageText.percent(1.4));
        assertEquals("none yet", UsageText.calls(HandlerTime.Sum.NONE, "events"));
        assertEquals("1,000 events, 0.50 ms on average, 12 ms at most", UsageText.calls(new HandlerTime.Sum(1000, 500_000_000L, 12_000_000L), "events"));
        assertEquals("1.5 s", UsageText.duration(1_500_000_000L));
        assertEquals("2 h 5 min", UsageText.duration(7_500_000_000_000L));
        assertEquals("no", UsageText.size(0));
        assertEquals("1 kB", UsageText.size(12));
        assertEquals("2.5 MB", UsageText.size(2_500_000));
    }
}
