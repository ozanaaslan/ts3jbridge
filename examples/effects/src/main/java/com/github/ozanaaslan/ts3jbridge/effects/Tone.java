package com.github.ozanaaslan.ts3jbridge.effects;

import java.util.List;

/** The effects that change the colour of the sound. */
final class Tone {

    private Tone() {}

    /** An effect whose filters are set anew when a slider moves or the number of channels changes. */
    abstract static class Filtered extends Stage {
        private List<Integer> current = List.of();
        private int count;

        @Override
        final void process(double[] s, int channels, List<Integer> values) {
            if (channels != count) {
                count = channels;
                start(channels);
                current = List.of();
            }
            if (!values.equals(current)) {
                current = values;
                set(values);
            }
            run(s, channels, values);
        }

        abstract void start(int channels);

        abstract void set(List<Integer> values);

        abstract void run(double[] s, int channels, List<Integer> values);
    }

    /** 24 dB per octave at both ends. */
    static final class Filter extends Filtered {
        private static final double[] Q = {0.541, 1.307};
        private Biquad[] low;
        private Biquad[] high;
        private boolean cutLow;
        private boolean cutHigh;

        @Override
        void start(int channels) {
            low = Biquad.many(2 * channels);
            high = Biquad.many(2 * channels);
        }

        @Override
        void set(List<Integer> values) {
            cutLow = values.get(0) > 20;
            cutHigh = values.get(1) < 20;
            for (int i = 0; i < low.length; i++) {
                low[i].highPass(values.get(0), Q[i % 2]);
                high[i].lowPass(values.get(1) * 1000, Q[i % 2]);
            }
        }

        @Override
        void run(double[] s, int channels, List<Integer> values) {
            for (int i = 0; i < s.length; i++) {
                int c = 2 * (i % channels);
                if (cutLow) {
                    s[i] = low[c + 1].next(low[c].next(s[i]));
                }
                if (cutHigh) {
                    s[i] = high[c + 1].next(high[c].next(s[i]));
                }
            }
        }
    }

    /** Shelves at both ends and bells in between. */
    static final class Equalizer extends Filtered {
        static final double[] HERTZ = {60, 120, 250, 500, 1000, 2000, 4000, 6000, 10_000, 15_000};
        private Biquad[] filters;

        @Override
        void start(int channels) {
            filters = Biquad.many(HERTZ.length * channels);
        }

        @Override
        void set(List<Integer> values) {
            for (int i = 0; i < filters.length; i++) {
                int band = i % HERTZ.length;
                if (band == 0 || band == HERTZ.length - 1) {
                    filters[i].shelf(HERTZ[band], band == 0, values.get(band));
                } else {
                    filters[i].bell(HERTZ[band], 1.4, values.get(band));
                }
            }
        }

        @Override
        void run(double[] s, int channels, List<Integer> values) {
            for (int band = 0; band < HERTZ.length; band++) {
                if (values.get(band) != 0) {
                    for (int i = 0; i < s.length; i++) {
                        s[i] = filters[i % channels * HERTZ.length + band].next(s[i]);
                    }
                }
            }
        }
    }

    /** Overtones of the lowest sounds: small speakers can play those, and the ear adds the bass. */
    static final class Bass extends Filtered {
        private Biquad[] filters;

        @Override
        void start(int channels) {
            filters = Biquad.many(3 * channels);
        }

        @Override
        void set(List<Integer> values) {
            for (int i = 0; i < filters.length; i += 3) {
                filters[i].lowPass(values.get(1), 0.707);
                filters[i + 1].highPass(50, 0.707);
                filters[i + 2].lowPass(values.get(1) * 3.0, 0.707);
            }
        }

        @Override
        void run(double[] s, int channels, List<Integer> values) {
            double amount = values.get(0) / 100.0;
            for (int i = 0; i < s.length; i++) {
                int c = 3 * (i % channels);
                double low = filters[c].next(s[i]);
                double bent = Math.tanh(4 * low + 0.3) - Math.tanh(0.3);
                s[i] += amount * (low * 0.6 + 0.35 * filters[c + 2].next(filters[c + 1].next(bent)));
            }
        }
    }

    /** Overtones of the highs, made from the highs themselves. */
    static final class Exciter extends Filtered {
        private static final double FOLLOW = speed(0.01);
        private Biquad[] filters;
        private double[] level;

        @Override
        void start(int channels) {
            filters = Biquad.many(2 * channels);
            level = new double[channels];
        }

        @Override
        void set(List<Integer> values) {
            for (int i = 0; i < filters.length; i++) {
                filters[i].highPass(values.get(1) * 1000, 0.707);
            }
        }

        @Override
        void run(double[] s, int channels, List<Integer> values) {
            double amount = 1.5 * values.get(0) / 100;
            for (int i = 0; i < s.length; i++) {
                int c = i % channels;
                double high = filters[2 * c].next(s[i]);
                level[c] += (Math.abs(high) - level[c]) * FOLLOW;
                double most = 1.5 * level[c] + 1e-5; // so that quiet highs are bent as much as loud ones
                double bent = most * Math.tanh(3 * high / most) + 0.5 * high * high / most;
                s[i] += amount * filters[2 * c + 1].next(bent);
            }
        }
    }

    /** Lifts the first milliseconds of consonants. */
    static final class Crystalizer extends Filtered {
        private static final double FAST = speed(0.001);
        private static final double SLOW = speed(0.04);
        private Biquad[] filters;
        private double fast;
        private double slow;

        @Override
        void start(int channels) {
            filters = Biquad.many(channels);
        }

        @Override
        void set(List<Integer> values) {
            for (Biquad f : filters) {
                f.highPass(1500, 0.707);
            }
        }

        @Override
        void run(double[] s, int channels, List<Integer> values) {
            double amount = values.get(0) / 100.0;
            double[] high = new double[channels];
            for (int i = 0; i < s.length; i += channels) {
                double peak = 0;
                for (int c = 0; c < channels; c++) {
                    high[c] = filters[c].next(s[i + c]);
                    peak = Math.max(peak, Math.abs(high[c]));
                }
                fast += (peak - fast) * FAST;
                slow += (peak - slow) * SLOW;
                double lift = amount * (0.4 + Math.min(2, Math.max(0, fast / (slow + 0.001) - 1)));
                for (int c = 0; c < channels; c++) {
                    s[i + c] += high[c] * lift;
                }
            }
        }
    }
}
