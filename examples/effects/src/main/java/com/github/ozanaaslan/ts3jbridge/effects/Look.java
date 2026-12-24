package com.github.ozanaaslan.ts3jbridge.effects;

import java.awt.BasicStroke;
import java.awt.Color;
import java.awt.Component;
import java.awt.Cursor;
import java.awt.Dimension;
import java.awt.Font;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.Insets;
import java.awt.Rectangle;
import java.awt.RenderingHints;
import java.awt.Toolkit;
import java.awt.event.MouseEvent;
import java.awt.geom.Ellipse2D;
import java.awt.geom.RoundRectangle2D;
import java.util.Map;
import javax.swing.BorderFactory;
import javax.swing.JButton;
import javax.swing.JComponent;
import javax.swing.JScrollBar;
import javax.swing.JSlider;
import javax.swing.UIManager;
import javax.swing.border.AbstractBorder;
import javax.swing.plaf.basic.BasicButtonUI;
import javax.swing.plaf.basic.BasicScrollBarUI;
import javax.swing.plaf.basic.BasicSliderUI;

/**
 * Colours and shapes of the window. Everything starts from the colours Swing has at that moment, which
 * follow TeamSpeak's skin and the system, light or dark.
 */
final class Look {

    static final double CORNER = 6;

    private Look() {}

    // ---- colours

    static Color background() {
        return color("Panel.background", Color.LIGHT_GRAY);
    }

    static Color text() {
        return color("Label.foreground", Color.BLACK);
    }

    static Color highlight() {
        return color("textHighlight", new Color(0x4F7CAC));
    }

    static Color quiet() {
        return mix(background(), text(), 0.62);
    }

    /** A surface a little above the background. */
    static Color card() {
        return dark() ? mix(background(), Color.WHITE, 0.07) : mix(background(), Color.WHITE, 0.75);
    }

    static Color line() {
        return mix(background(), text(), plain() ? 1 : 0.16);
    }

    static boolean dark() {
        Color b = background();
        return 0.2126 * b.getRed() + 0.7152 * b.getGreen() + 0.0722 * b.getBlue() < 115;
    }

    /** High contrast: no tints, clear outlines. */
    static boolean plain() {
        return Boolean.TRUE.equals(Toolkit.getDefaultToolkit().getDesktopProperty("win.highContrast.on"));
    }

    private static Color color(String key, Color fallback) {
        Color c = UIManager.getColor(key);
        return c == null ? fallback : new Color(c.getRGB());
    }

    static Color mix(Color a, Color b, double t) {
        return new Color((int) Math.round(a.getRed() + (b.getRed() - a.getRed()) * t),
                (int) Math.round(a.getGreen() + (b.getGreen() - a.getGreen()) * t),
                (int) Math.round(a.getBlue() + (b.getBlue() - a.getBlue()) * t));
    }

    // ---- shapes

    static Graphics2D smooth(Graphics g) {
        Graphics2D g2 = (Graphics2D) g.create();
        if (Toolkit.getDefaultToolkit().getDesktopProperty("awt.font.desktophints") instanceof Map<?, ?> hints) {
            g2.addRenderingHints(hints);
        }
        g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
        g2.setRenderingHint(RenderingHints.KEY_STROKE_CONTROL, RenderingHints.VALUE_STROKE_PURE);
        return g2;
    }

    static RoundRectangle2D round(double x, double y, double w, double h, double corner) {
        return new RoundRectangle2D.Double(x, y, w, h, corner, corner);
    }

    static void ring(Graphics2D g, Component c, Color color, double width, double corner) {
        g.setColor(color);
        g.setStroke(new BasicStroke((float) width));
        g.draw(round(width / 2, width / 2, c.getWidth() - width, c.getHeight() - width, corner));
    }

    // ---- controls

    /** A flat button; the main one is filled with the highlight colour. */
    static final class Flat extends JButton {
        private static final long serialVersionUID = 1L;
        private final boolean main;

        Flat(String text, boolean main, Runnable action) {
            super(text);
            this.main = main;
            setOpaque(false);
            setContentAreaFilled(false);
            setFocusPainted(false);
            setRolloverEnabled(true);
            setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
            addActionListener(e -> action.run());
        }

        @Override
        public void updateUI() {
            setUI(new BasicButtonUI());
            setBorder(BorderFactory.createEmptyBorder(5, 12, 5, 12));
        }

        @Override
        public Color getForeground() {
            if (!main) {
                return isEnabled() ? text() : quiet();
            }
            Color h = highlight();
            return 0.2126 * h.getRed() + 0.7152 * h.getGreen() + 0.0722 * h.getBlue() < 160 ? Color.WHITE : Color.BLACK;
        }

        @Override
        protected void paintComponent(Graphics g) {
            Graphics2D g2 = smooth(g);
            Color fill = main ? highlight() : card();
            if (getModel().isPressed()) {
                fill = mix(fill, text(), 0.2);
            } else if (getModel().isRollover()) {
                fill = main ? mix(fill, Color.WHITE, 0.15) : mix(fill, text(), 0.08);
            }
            g2.setColor(fill);
            g2.fill(round(0.5, 0.5, getWidth() - 1, getHeight() - 1, CORNER));
            if (!main || isFocusOwner() || plain()) {
                ring(g2, this, isFocusOwner() ? main ? text() : highlight() : line(), isFocusOwner() ? 1.6 : 1, CORNER);
            }
            g2.dispose();
            super.paintComponent(g);
        }
    }

    /** A thin slider with a round knob. */
    static final class Slim extends JSlider {
        private static final long serialVersionUID = 1L;

        Slim(int min, int max, int value) {
            this(HORIZONTAL, min, max, value);
        }

        Slim(int orientation, int min, int max, int value) {
            super(orientation, min, max, Math.max(min, Math.min(max, value)));
            setOpaque(false);
            setFocusable(true);
        }

        @Override
        public Dimension getPreferredSize() {
            return getOrientation() == VERTICAL ? new Dimension(22, 110) : new Dimension(90, 22);
        }

        @Override
        public Dimension getMinimumSize() {
            return getOrientation() == VERTICAL ? new Dimension(18, 80) : new Dimension(50, 22);
        }

        @Override
        public void updateUI() {
            setUI(new BasicSliderUI(this) {
                @Override
                protected Dimension getThumbSize() {
                    return new Dimension(14, 14);
                }

                /** A click on the line goes there, instead of one step into that direction. */
                @Override
                protected TrackListener createTrackListener(JSlider slider) {
                    return new TrackListener() {
                        @Override
                        public void mousePressed(MouseEvent e) {
                            if (slider.isEnabled() && !thumbRect.contains(e.getPoint())) {
                                slider.setValueIsAdjusting(true);
                                slider.setValue(slider.getOrientation() == VERTICAL ? valueForYPosition(e.getY()) : valueForXPosition(e.getX()));
                            }
                            super.mousePressed(e);
                        }
                    };
                }

                @Override
                public void paintFocus(Graphics g) {}

                @Override
                public void paintTrack(Graphics g) {
                    Graphics2D g2 = smooth(g);
                    if (slider.getOrientation() == VERTICAL) { // from the middle, for values around 0
                        double x = trackRect.getCenterX() - 2;
                        double middle = trackRect.getCenterY();
                        double knob = thumbRect.getCenterY();
                        g2.setColor(line());
                        g2.fill(round(x, trackRect.y, 4, trackRect.height, 4));
                        g2.setColor(highlight());
                        g2.fill(round(x, Math.min(middle, knob), 4, Math.abs(knob - middle), 4));
                        g2.dispose();
                        return;
                    }
                    double y = trackRect.getCenterY() - 2;
                    g2.setColor(line());
                    g2.fill(round(trackRect.x, y, trackRect.width, 4, 4));
                    g2.setColor(highlight());
                    g2.fill(round(trackRect.x, y, Math.max(0, thumbRect.getCenterX() - trackRect.x), 4, 4));
                    g2.dispose();
                }

                @Override
                public void paintThumb(Graphics g) {
                    Graphics2D g2 = smooth(g);
                    Ellipse2D knob = new Ellipse2D.Double(thumbRect.x + 1, thumbRect.y + 1, thumbRect.width - 2, thumbRect.height - 2);
                    g2.setColor(dark() ? text() : Color.WHITE);
                    g2.fill(knob);
                    g2.setColor(slider.isFocusOwner() ? highlight() : mix(background(), Color.BLACK, 0.4));
                    g2.setStroke(new BasicStroke(slider.isFocusOwner() ? 2f : 1f));
                    g2.draw(knob);
                    g2.dispose();
                }
            });
        }
    }

    /** A thin scroll bar without arrows. */
    static void slimScrollBar(JScrollBar bar) {
        class Ui extends BasicScrollBarUI {
            private JButton none() {
                JButton b = new JButton();
                b.setPreferredSize(new Dimension(0, 0));
                return b;
            }

            @Override
            protected JButton createDecreaseButton(int orientation) {
                return none();
            }

            @Override
            protected JButton createIncreaseButton(int orientation) {
                return none();
            }

            @Override
            protected void paintTrack(Graphics g, JComponent c, Rectangle r) {}

            @Override
            protected void paintThumb(Graphics g, JComponent c, Rectangle r) {
                Graphics2D g2 = smooth(g);
                g2.setColor(mix(background(), text(), isDragging || isThumbRollover() ? 0.5 : 0.28));
                g2.fill(round(r.x + 4, r.y, r.width - 4, r.height, 6));
                g2.dispose();
            }
        }
        bar.setUI(new Ui());
        bar.setOpaque(false);
        bar.setBorder(BorderFactory.createEmptyBorder());
        bar.setPreferredSize(new Dimension(11, 0));
    }

    /** The outline of a text field, with room around the text. */
    static final class FieldBorder extends AbstractBorder {
        private static final long serialVersionUID = 1L;

        @Override
        public Insets getBorderInsets(Component c, Insets i) {
            i.set(5, 9, 5, 9);
            return i;
        }

        @Override
        public void paintBorder(Component c, Graphics g, int x, int y, int w, int h) {
            Graphics2D g2 = smooth(g);
            ring(g2, c, c.isFocusOwner() ? highlight() : line(), c.isFocusOwner() ? 1.6 : 1, CORNER);
            g2.dispose();
        }
    }

    static Font bold(Component c) {
        return c.getFont().deriveFont(Font.BOLD);
    }

    static Font small(Component c) {
        return c.getFont().deriveFont(c.getFont().getSize2D() * 0.92f);
    }

}
