package com.github.ozanaaslan.ts3jbridge.effects;

/** One filter for one channel (formulas of the "Audio EQ Cookbook"). */
final class Biquad {

    private double b0 = 1;
    private double b1;
    private double b2;
    private double a1;
    private double a2;
    private double m0;
    private double m1;

    double next(double x) {
        double y = b0 * x + m0;
        m0 = b1 * x - a1 * y + m1;
        m1 = b2 * x - a2 * y;
        return y;
    }

    private void set(double b0, double b1, double b2, double a0, double a1, double a2) {
        this.b0 = b0 / a0;
        this.b1 = b1 / a0;
        this.b2 = b2 / a0;
        this.a1 = a1 / a0;
        this.a2 = a2 / a0;
    }

    private static double angle(double hertz) {
        return 2 * Math.PI * hertz / Stage.RATE;
    }

    /** @param q 0.707 is flat up to the edge */
    void lowPass(double hertz, double q) {
        double cos = Math.cos(angle(hertz));
        double alpha = Math.sin(angle(hertz)) / (2 * q);
        set((1 - cos) / 2, 1 - cos, (1 - cos) / 2, 1 + alpha, -2 * cos, 1 - alpha);
    }

    void highPass(double hertz, double q) {
        double cos = Math.cos(angle(hertz));
        double alpha = Math.sin(angle(hertz)) / (2 * q);
        set((1 + cos) / 2, -1 - cos, (1 + cos) / 2, 1 + alpha, -2 * cos, 1 - alpha);
    }

    void bell(double hertz, double q, double db) {
        double a = Math.pow(10, db / 40);
        double cos = Math.cos(angle(hertz));
        double alpha = Math.sin(angle(hertz)) / (2 * q);
        set(1 + alpha * a, -2 * cos, 1 - alpha * a, 1 + alpha / a, -2 * cos, 1 - alpha / a);
    }

    /** @param low everything below the frequency, otherwise everything above */
    void shelf(double hertz, boolean low, double db) {
        double a = Math.pow(10, db / 40);
        double cos = Math.cos(angle(hertz));
        double root = Math.sqrt(2 * a) * Math.sin(angle(hertz));
        double d = low ? 1 : -1;
        set(a * (a + 1 - d * (a - 1) * cos + root), d * 2 * a * (a - 1 - d * (a + 1) * cos), a * (a + 1 - d * (a - 1) * cos - root),
                a + 1 + d * (a - 1) * cos + root, -d * 2 * (a - 1 + d * (a + 1) * cos), a + 1 + d * (a - 1) * cos - root);
    }

    static Biquad[] many(int n) {
        Biquad[] all = new Biquad[n];
        for (int i = 0; i < n; i++) {
            all[i] = new Biquad();
        }
        return all;
    }
}
