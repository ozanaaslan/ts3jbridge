package com.github.ozanaaslan.ts3jbridge.effects;

import java.awt.BasicStroke;
import java.awt.Color;
import java.awt.Dimension;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.geom.Path2D;
import java.util.Arrays;
import javax.swing.JComponent;

/** How loud the lows and highs are: before the chain as an area, after it as a line. */
final class Spectrum extends JComponent {

    private static final long serialVersionUID = 1L;
    private static final int POINTS = 72;
    private static final double LOWEST = 50;
    private static final double HIGHEST = 16_000;
    private static final double QUIETEST = -84;
    private static final double LOUDEST = -12;
    private static final int[] MARKS = {100, 1000, 10_000};

    private final double[] before = new double[POINTS];
    private final double[] after = new double[POINTS];

    Spectrum() {
        Arrays.fill(before, QUIETEST);
        Arrays.fill(after, QUIETEST);
        setToolTipText("Area: before the effects. Line: after them");
    }

    void show(Meter meter) {
        if (move(before, bands(meter.before.takeRecent())) | move(after, bands(meter.after.takeRecent()))) {
            repaint();
        }
    }

    private static boolean move(double[] shown, double[] now) {
        boolean moved = false;
        for (int i = 0; i < shown.length; i++) {
            double next = Math.max(QUIETEST, Math.max(now[i], shown[i] - 3)); // rises at once, falls slowly
            moved |= Math.abs(next - shown[i]) > 0.1;
            shown[i] = next;
        }
        return moved;
    }

    private static double hertz(double place) {
        return LOWEST * Math.pow(HIGHEST / LOWEST, place);
    }

    /** The level in dB around each point of the picture. */
    static double[] bands(double[] samples) {
        int n = samples.length;
        double[] re = new double[n];
        double[] im = new double[n];
        for (int i = 0; i < n; i++) {
            re[i] = samples[i] * (0.5 - 0.5 * Math.cos(2 * Math.PI * i / n));
        }
        transform(re, im);
        double[] out = new double[POINTS];
        for (int p = 0; p < POINTS; p++) {
            double from = hertz((p - 0.5) / (POINTS - 1)) * n / Stage.RATE;
            double to = hertz((p + 0.5) / (POINTS - 1)) * n / Stage.RATE;
            double most = 0;
            for (int k = (int) Math.round(from); k <= Math.max(Math.round(from), Math.min(n / 2, (int) to)); k++) {
                most = Math.max(most, Math.hypot(re[k], im[k]));
            }
            out[p] = Stage.db(most * 4 / n); // a full tone is 0 dB
        }
        return out;
    }

    /** The usual fast Fourier transform; the length is a power of two. */
    private static void transform(double[] re, double[] im) {
        int n = re.length;
        for (int i = 1, j = 0; i < n; i++) {
            int bit = n >> 1;
            for (; (j & bit) != 0; bit >>= 1) {
                j ^= bit;
            }
            j ^= bit;
            if (i < j) {
                double t = re[i];
                re[i] = re[j];
                re[j] = t;
            }
        }
        for (int size = 2; size <= n; size *= 2) {
            for (int k = 0; k < size / 2; k++) {
                double cos = Math.cos(2 * Math.PI * k / size);
                double sin = -Math.sin(2 * Math.PI * k / size);
                for (int a = k; a < n; a += size) {
                    int b = a + size / 2;
                    double x = re[b] * cos - im[b] * sin;
                    double y = re[b] * sin + im[b] * cos;
                    re[b] = re[a] - x;
                    im[b] = im[a] - y;
                    re[a] += x;
                    im[a] += y;
                }
            }
        }
    }

    @Override
    public Dimension getPreferredSize() {
        return new Dimension(200, 84);
    }

    @Override
    protected void paintComponent(Graphics g) {
        Graphics2D g2 = Look.smooth(g);
        g2.setColor(Look.card());
        g2.fill(Look.round(0, 0, getWidth(), getHeight(), Look.CORNER));
        g2.setFont(Look.small(this));
        var metrics = g2.getFontMetrics();
        for (int mark : MARKS) {
            int x = (int) Math.round(Math.log(mark / LOWEST) / Math.log(HIGHEST / LOWEST) * getWidth());
            g2.setColor(Look.line());
            g2.drawLine(x, 1, x, getHeight() - 2);
            g2.setColor(Look.quiet());
            g2.drawString(mark < 1000 ? mark + " Hz" : mark / 1000 + " kHz", x + 4, metrics.getAscent() + 2);
        }
        Color accent = Look.highlight();
        Path2D area = path(before);
        area.lineTo(getWidth(), getHeight());
        area.lineTo(0, getHeight());
        area.closePath();
        java.awt.Shape whole = g2.getClip();
        g2.clip(Look.round(0, 0, getWidth(), getHeight(), Look.CORNER));
        g2.setColor(Look.mix(Look.card(), Look.text(), 0.18));
        g2.fill(area);
        g2.setColor(accent);
        g2.setStroke(new BasicStroke(1.6f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
        g2.draw(path(after));
        g2.setClip(whole);
        Look.ring(g2, this, Look.line(), 1, Look.CORNER);
        g2.dispose();
    }

    private Path2D path(double[] levels) {
        Path2D path = new Path2D.Double();
        for (int i = 0; i < POINTS; i++) {
            double x = i * getWidth() / (POINTS - 1.0);
            double y = getHeight() * (1 - Math.min(1, (levels[i] - QUIETEST) / (LOUDEST - QUIETEST))) + 1;
            if (i == 0) {
                path.moveTo(x, y);
            } else {
                path.lineTo(x, y);
            }
        }
        return path;
    }
}
