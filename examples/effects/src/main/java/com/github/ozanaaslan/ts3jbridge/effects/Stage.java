package com.github.ozanaaslan.ts3jbridge.effects;

import java.util.List;

/**
 * One effect at work on one stream. Samples are from -1 to 1 with the channels interleaved; all
 * channels get the same gain, so that nothing moves from left to right. Only {@link Room.Pitch} delays the sound.
 */
abstract class Stage {

    static final double RATE = 48_000;

    abstract void process(double[] s, int channels, List<Integer> values);

    static Stage of(Kind kind) {
        return switch (kind) {
            case GATE -> new Gate();
            case FILTER -> new Tone.Filter();
            case EXPANDER -> new Expander();
            case EQUALIZER -> new Tone.Equalizer();
            case DE_ESSER -> new DeEsser();
            case COMPRESSOR -> new Compressor();
            case MULTIBAND -> new Multiband();
            case BASS -> new Tone.Bass();
            case EXCITER -> new Tone.Exciter();
            case CRYSTALIZER -> new Tone.Crystalizer();
            case PITCH -> new Room.Pitch();
            case ECHO -> new Room.Echo();
            case REVERB -> new Room.Reverb();
            case EVEN_VOLUME -> new EvenVolume();
            case LEVEL -> new Level();
            case MAXIMIZER -> new Maximizer();
            case LIMITER -> new Limiter();
        };
    }

    static double gain(double db) {
        return Math.pow(10, db / 20);
    }

    static double db(double gain) {
        return 20 * Math.log10(Math.max(gain, 1e-6));
    }

    /** How far a value gets towards its goal with each sample if it takes about this long. */
    static double speed(double seconds) {
        return 1 - Math.exp(-1 / (seconds * RATE));
    }

    static double peak(double[] s, int at, int channels) {
        double peak = 0;
        for (int c = 0; c < channels; c++) {
            peak = Math.max(peak, Math.abs(s[at + c]));
        }
        return peak;
    }

    static void scale(double[] s, int at, int channels, double gain) {
        for (int c = 0; c < channels; c++) {
            s[at + c] *= gain;
        }
    }

    private static final class Gate extends Stage {
        private static final double FALL = speed(0.03);
        private static final double OPEN = speed(0.002);
        private static final double CLOSE = speed(0.06);
        private double level;
        private double gain = -1;
        private int hold;

        @Override
        void process(double[] s, int channels, List<Integer> values) {
            double open = gain(values.get(0));
            double close = open * 0.6; // a little lower, so that it does not flutter
            int longest = values.get(1) * 48;
            double closed = gain(-values.get(2));
            gain = Math.max(gain, closed);
            for (int i = 0; i < s.length; i += channels) {
                double peak = peak(s, i, channels);
                level = peak > level ? peak : level + (peak - level) * FALL;
                if (level > open || hold > 0 && level > close) {
                    hold = longest;
                } else if (hold > 0) {
                    hold--;
                }
                gain += ((hold > 0 ? 1 : closed) - gain) * (hold > 0 ? OPEN : CLOSE);
                scale(s, i, channels, gain);
            }
        }
    }

    private static final class DeEsser extends Stage {
        private static final double SPLIT = 1 - Math.exp(-2 * Math.PI * 5000 / RATE);
        private static final double FOLLOW = speed(0.004);
        private double[] low = {};
        private double highs;
        private double all;

        @Override
        void process(double[] s, int channels, List<Integer> values) {
            if (low.length != channels) {
                low = new double[channels];
            }
            double most = gain(-values.get(0) * 0.15); // up to 15 dB less highs, which makes an s about 6 dB softer
            for (int i = 0; i < s.length; i += channels) {
                double high = 0;
                for (int c = 0; c < channels; c++) {
                    low[c] += SPLIT * (s[i + c] - low[c]);
                    high = Math.max(high, Math.abs(s[i + c] - low[c]));
                }
                highs += (high - highs) * FOLLOW;
                all += (peak(s, i, channels) - all) * FOLLOW;
                double share = all < 0.003 ? 0 : highs / all; // about 0.2 in vowels, 0.7 in an s
                double gain = 1 - (1 - most) * Math.max(0, Math.min(1, (share - 0.35) / 0.25));
                for (int c = 0; c < channels; c++) {
                    s[i + c] = low[c] + (s[i + c] - low[c]) * gain;
                }
            }
        }
    }

    private static final class Expander extends Stage {
        private static final double FALL = speed(0.05);
        private static final double FOLLOW = speed(0.01);
        private double level;
        private double reduction; // dB

        @Override
        void process(double[] s, int channels, List<Integer> values) {
            for (int i = 0; i < s.length; i += channels) {
                double peak = peak(s, i, channels);
                level = peak > level ? peak : level + (peak - level) * FALL;
                double wanted = Math.min(60, Math.max(0, values.get(0) - db(level)) * (values.get(1) - 1));
                reduction += (wanted - reduction) * FOLLOW;
                scale(s, i, channels, gain(-reduction));
            }
        }
    }

    /** By how much a compressor turns down. */
    private static final class Reduction {
        private double db;

        double next(double peak, double start, double ratio, double attack, double release) {
            double wanted = Math.max(0, db(peak) - start) * (1 - 1 / ratio);
            db += (wanted - db) * (wanted > db ? attack : release);
            return db;
        }
    }

    private static final class Compressor extends Stage {
        private final Reduction reduction = new Reduction();

        @Override
        void process(double[] s, int channels, List<Integer> values) {
            double attack = speed(values.get(3) / 1000.0);
            double release = speed(values.get(4) / 1000.0);
            for (int i = 0; i < s.length; i += channels) {
                scale(s, i, channels, gain(values.get(2) - reduction.next(peak(s, i, channels), values.get(0), values.get(1), attack, release)));
            }
        }
    }

    /** Three compressors, split at 250 and 3000 Hz so that the parts add up to the original ("Linkwitz-Riley"). */
    private static final class Multiband extends Stage {
        private static final double Q = 0.7071;
        private static final double[] ATTACK = {speed(0.015), speed(0.006), speed(0.002)};
        private static final double[] RELEASE = {speed(0.2), speed(0.13), speed(0.08)};
        private final Reduction[] reductions = {new Reduction(), new Reduction(), new Reduction()};
        private Biquad[] filters = {};

        @Override
        void process(double[] s, int channels, List<Integer> values) {
            if (filters.length != 12 * channels) {
                filters = Biquad.many(12 * channels);
                for (int i = 0; i < filters.length; i++) {
                    double hertz = i % 12 < 4 ? 250 : 3000;
                    if (i % 4 < 2) {
                        filters[i].lowPass(hertz, Q);
                    } else {
                        filters[i].highPass(hertz, Q);
                    }
                }
            }
            double[] parts = new double[3 * channels];
            for (int i = 0; i < s.length; i += channels) {
                for (int c = 0; c < channels; c++) {
                    double low = twice(12 * c, s[i + c]);
                    double rest = twice(12 * c + 2, s[i + c]);
                    parts[c] = twice(12 * c + 8, low) + twice(12 * c + 10, low); // turns the lows as the other split turns the rest
                    parts[channels + c] = twice(12 * c + 4, rest);
                    parts[2 * channels + c] = twice(12 * c + 6, rest);
                }
                for (int c = 0; c < channels; c++) {
                    s[i + c] = 0;
                }
                for (int band = 0; band < 3; band++) {
                    double gain = gain(values.get(4) - reductions[band].next(peak(parts, band * channels, channels), values.get(band), values.get(3), ATTACK[band], RELEASE[band]));
                    for (int c = 0; c < channels; c++) {
                        s[i + c] += parts[band * channels + c] * gain;
                    }
                }
            }
        }

        private double twice(int filter, double x) {
            return filters[filter + 1].next(filters[filter].next(x));
        }
    }

    private static final class Level extends Stage {
        private double gain = -1;

        @Override
        void process(double[] s, int channels, List<Integer> values) {
            double wanted = gain(values.get(0));
            double from = gain < 0 ? wanted : gain;
            for (int i = 0; i < s.length; i++) {
                s[i] *= from + (wanted - from) * i / s.length;
            }
            gain = wanted;
        }
    }

    private static final class Maximizer extends Stage {
        private final Stage louder = new Level();
        private final Stage limiter = new Limiter();

        @Override
        void process(double[] s, int channels, List<Integer> values) {
            louder.process(s, channels, values);
            limiter.process(s, channels, values.subList(1, 2));
        }
    }

    private static final class EvenVolume extends Stage {
        /** Quieter is not speech and must not be turned up. */
        private static final double PAUSE = gain(-50);
        private double power;
        private double gain = 1;

        @Override
        void process(double[] s, int channels, List<Integer> values) {
            double sum = 0;
            for (double v : s) {
                sum += v * v;
            }
            double now = sum / Math.max(1, s.length);
            double from = gain;
            if (now > PAUSE * PAUSE) {
                double seconds = s.length / channels / RATE;
                power = power == 0 ? now : power + (now - power) * (1 - Math.exp(-seconds / 0.4));
                double wanted = Math.max(gain(-15), Math.min(gain(18), gain(values.get(0)) / Math.sqrt(power)));
                gain += (wanted - gain) * (1 - Math.exp(-seconds / (wanted < gain ? 0.15 : 0.8))); // down quickly, up gently
            }
            for (int i = 0; i < s.length; i++) {
                s[i] *= from + (gain - from) * i / s.length;
            }
        }
    }

    private static final class Limiter extends Stage {
        private static final double RELEASE = speed(0.08);
        private double gain = 1;

        @Override
        void process(double[] s, int channels, List<Integer> values) {
            double most = gain(values.get(0));
            for (int i = 0; i < s.length; i += channels) {
                gain += (1 - gain) * RELEASE;
                double peak = peak(s, i, channels);
                if (peak * gain > most) {
                    gain = most / peak;
                }
                scale(s, i, channels, gain);
            }
        }
    }
}
