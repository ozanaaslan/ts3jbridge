package com.github.ozanaaslan.ts3jbridge.effects;

import java.util.List;

/** The effects that remember what was said a moment ago. */
final class Room {

    private Room() {}

    static final class Echo extends Stage {
        private double[] line = {};
        private int at;

        @Override
        void process(double[] s, int channels, List<Integer> values) {
            if (line.length != RATE * channels) {
                line = new double[(int) RATE * channels];
                at = 0;
            }
            int back = values.get(0) * 48 * channels;
            double again = values.get(1) / 100.0;
            double amount = values.get(2) / 100.0;
            for (int i = 0; i < s.length; i++) {
                double old = line[(at - back + line.length) % line.length];
                line[at] = s[i] + old * again;
                at = (at + 1) % line.length;
                s[i] += old * amount;
            }
        }
    }

    /** Eight echoes that feed themselves and four that blur them ("Freeverb"). */
    static final class Reverb extends Stage {
        private static final int[] COMBS = {1215, 1293, 1390, 1476, 1548, 1623, 1695, 1760};
        private static final int[] BLURS = {605, 480, 371, 245};
        private final double[][] combs = lines(COMBS);
        private final double[][] blurs = lines(BLURS);
        private final double[] dull = new double[COMBS.length];
        private int at;

        private static double[][] lines(int[] lengths) {
            double[][] lines = new double[lengths.length][];
            for (int i = 0; i < lines.length; i++) {
                lines[i] = new double[lengths[i]];
            }
            return lines;
        }

        @Override
        void process(double[] s, int channels, List<Integer> values) {
            double again = 0.7 + 0.28 * values.get(0) / 100;
            double amount = values.get(1) / 100.0;
            for (int i = 0; i < s.length; i += channels, at++) {
                double in = 0;
                for (int c = 0; c < channels; c++) {
                    in += s[i + c] / channels;
                }
                double out = 0;
                for (int k = 0; k < combs.length; k++) {
                    int p = at % combs[k].length;
                    double old = combs[k][p];
                    dull[k] += (old - dull[k]) * 0.75;
                    combs[k][p] = in * 0.06 + dull[k] * again;
                    out += old;
                }
                for (double[] blur : blurs) {
                    int p = at % blur.length;
                    double old = blur[p];
                    blur[p] = out + old * 0.5;
                    out = old - out;
                }
                for (int c = 0; c < channels; c++) {
                    s[i + c] += out * amount * 2;
                }
                if (at == Integer.MAX_VALUE - 1) {
                    at = -1;
                }
            }
        }
    }

    /**
     * Reads its memory faster or slower than it is written. When the reader comes too near or too far, it jumps by
     * whole waves of the voice and fades over, so that the jump is hard to hear.
     */
    static final class Pitch extends Stage {
        private static final int SIZE = 4096;
        private static final int FADE = 240;
        private static final int NEAR = 260;
        private static final int FAR = 1240;
        private static final int LEAST = 300;
        private static final int MOST = 960;
        private static final int COMPARE = 480;
        private double[] line = {};
        private double[] sum;
        private int at;
        private double delay;
        private double next;
        private int fade;

        @Override
        void process(double[] s, int channels, List<Integer> values) {
            if (line.length != SIZE * channels) {
                line = new double[SIZE * channels];
                sum = new double[SIZE];
                at = 0;
                delay = 700;
                fade = 0;
            }
            double drift = 1 - Math.pow(2, values.get(0) / 12.0);
            for (int i = 0; i < s.length; i += channels) {
                sum[at] = 0;
                for (int c = 0; c < channels; c++) {
                    line[at * channels + c] = s[i + c];
                    sum[at] += s[i + c];
                }
                if (fade == 0 && drift != 0 && (drift < 0 ? delay < NEAR : delay > FAR)) {
                    int jump = wave((int) delay, drift < 0 ? 1 : -1);
                    next = delay + jump;
                    fade = FADE;
                }
                double old = fade / (double) FADE;
                for (int c = 0; c < channels; c++) {
                    double v = read(delay, c, channels);
                    s[i + c] = fade == 0 ? v : v * old + read(next, c, channels) * (1 - old);
                }
                delay += drift;
                next += drift;
                if (fade > 0 && --fade == 0) {
                    delay = next;
                }
                at = (at + 1) % SIZE;
            }
        }

        /** The jump after which the sound goes on most alike. */
        private int wave(int from, int direction) {
            int best = LEAST;
            double most = -2;
            for (int jump = LEAST; jump <= MOST; jump++) {
                double both = 0;
                double power = 1e-9;
                for (int k = 0; k < COMPARE; k += 4) {
                    double a = sum[(at - from - k + 2 * SIZE) % SIZE];
                    double b = sum[(at - from - direction * jump - k + 2 * SIZE) % SIZE];
                    both += a * b;
                    power += b * b;
                }
                double alike = both / Math.sqrt(power);
                if (alike > most) {
                    most = alike;
                    best = jump;
                }
            }
            return direction * best;
        }

        private double read(double back, int c, int channels) {
            double place = at - back + SIZE;
            int i = (int) place;
            double part = place - i;
            return line[i % SIZE * channels + c] * (1 - part) + line[(i + 1) % SIZE * channels + c] * part;
        }
    }
}
