package com.github.ozanaaslan.ts3jbridge.runtime.manager;

import com.github.ozanaaslan.ts3jbridge.runtime.event.HandlerTime;
import java.util.Locale;

/** Numbers of the module details in words. */
final class UsageText {

    private UsageText() {
    }

    static String percent(double share) {
        double p = share * 100;
        return p == 0 ? "0 %" : p < 0.1 ? "less than 0.1 %" : String.format(Locale.ROOT, p < 10 ? "%.1f %%" : "%.0f %%", p);
    }

    static String calls(HandlerTime.Sum s, String what) {
        return s.calls() == 0 ? "none yet" : String.format(Locale.ROOT, "%,d %s, %s on average, %s at most",
                s.calls(), what, millis(s.nanos() / s.calls()), millis(s.longest()));
    }

    static String millis(long nanos) {
        double ms = nanos / 1e6;
        return ms < 0.01 ? "less than 0.01 ms" : String.format(Locale.ROOT, ms < 10 ? "%.2f ms" : "%.0f ms", ms);
    }

    static String duration(long nanos) {
        long s = nanos / 1_000_000_000L;
        return s < 60 ? String.format(Locale.ROOT, s < 10 ? "%.1f s" : "%.0f s", nanos / 1e9) : s < 3600 ? s / 60 + " min" : s / 3600 + " h " + s % 3600 / 60 + " min";
    }

    static String size(long bytes) {
        return bytes == 0 ? "no" : bytes < 1_000_000 ? Math.max(1, bytes / 1000) + " kB"
                : bytes < 1_000_000_000 ? String.format(Locale.ROOT, "%.1f MB", bytes / 1e6) : String.format(Locale.ROOT, "%.1f GB", bytes / 1e9);
    }
}
