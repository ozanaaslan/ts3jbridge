package com.github.ozanaaslan.ts3jbridge.effects;

import java.util.EnumMap;
import java.util.Map;

/** What goes into a chain and comes out of it, for the window. */
final class Meter {

    static final class Level {
        /** How many samples the spectrum looks at. */
        static final int WINDOW = 2048;
        private final double[] recent = new double[WINDOW];
        private int at;
        private double peak;

        synchronized void add(double[] samples, int channels) {
            for (int i = 0; i < samples.length; i += channels) {
                double sum = 0;
                for (int c = 0; c < channels; c++) {
                    peak = Math.max(peak, Math.abs(samples[i + c]));
                    sum += samples[i + c];
                }
                recent[at] = sum / channels;
                at = (at + 1) % WINDOW;
            }
        }

        /** The loudest sample since the last call, in dB (0 is the most, about -120 silence). */
        synchronized double take() {
            double p = peak;
            peak = 0;
            return Stage.db(p);
        }

        /** The last samples, oldest first; they are taken away, so that silence follows when nothing comes any more. */
        synchronized double[] takeRecent() {
            double[] out = new double[WINDOW];
            for (int i = 0; i < WINDOW; i++) {
                out[i] = recent[(at + i) % WINDOW];
                recent[(at + i) % WINDOW] *= 0.5;
            }
            return out;
        }
    }

    final Level before = new Level();
    final Level after = new Level();
    private final Map<Kind, Double> changes = new EnumMap<>(Kind.class);

    static double power(double[] samples) {
        double sum = 0;
        for (double s : samples) {
            sum += s * s;
        }
        return sum / Math.max(1, samples.length);
    }

    synchronized void changed(Kind kind, double before, double after) {
        double db = before < 1e-6 ? 0 : Math.max(-60, 10 * Math.log10((after + 1e-12) / before)); // below -60 dB it says nothing
        changes.merge(kind, db, (old, now) -> old + (now - old) * 0.2);
    }

    /** By how many dB this effect made the sound louder or quieter lately. */
    synchronized double change(Kind kind) {
        double db = changes.getOrDefault(kind, 0.0);
        changes.put(kind, db * 0.95); // goes back when nobody talks
        return db;
    }
}
