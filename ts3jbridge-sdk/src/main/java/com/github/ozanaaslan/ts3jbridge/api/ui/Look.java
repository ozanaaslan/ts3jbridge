package com.github.ozanaaslan.ts3jbridge.api.ui;

import java.awt.BasicStroke;
import java.awt.Color;
import java.awt.Component;
import java.awt.Cursor;
import java.awt.Dimension;
import java.awt.Font;
import java.awt.Graphics2D;
import java.awt.Graphics;
import java.awt.Insets;
import java.awt.Rectangle;
import java.awt.RenderingHints;
import java.awt.Toolkit;
import java.awt.event.MouseEvent;
import java.awt.geom.Ellipse2D;
import java.awt.geom.RoundRectangle2D;
import java.util.Map;
import javax.swing.BorderFactory;
import javax.swing.DefaultListCellRenderer;
import javax.swing.JButton;
import javax.swing.JComboBox;
import javax.swing.JComponent;
import javax.swing.JList;
import javax.swing.JPanel;
import javax.swing.JScrollBar;
import javax.swing.JSlider;
import javax.swing.UIManager;
import javax.swing.border.AbstractBorder;
import javax.swing.plaf.basic.BasicButtonUI;
import javax.swing.plaf.basic.BasicComboBoxUI;
import javax.swing.plaf.basic.BasicScrollBarUI;
import javax.swing.plaf.basic.BasicSliderUI;

/**
 * Colours, shapes and controls for flat Swing windows. Everything starts from the colours Swing has at that moment,
 * which follow TeamSpeak's skin and the system, light or dark. A module can extend it with shapes of its own.
 */
public class Look {

    public static final double CORNER = 6;

    protected Look() {}

    // ---- colours

    public static Color background() {
        return color("Panel.background", Color.LIGHT_GRAY);
    }

    public static Color text() {
        return color("Label.foreground", Color.BLACK);
    }

    public static Color highlight() {
        return color("textHighlight", new Color(0x4F7CAC));
    }

    public static Color quiet() {
        return mix(background(), text(), 0.62);
    }

    /** A surface a little above the background. */
    public static Color card() {
        return dark() ? mix(background(), Color.WHITE, 0.07) : mix(background(), Color.WHITE, 0.75);
    }

    public static Color line() {
        return mix(background(), text(), plain() ? 1 : 0.16);
    }

    public static boolean dark() {
        Color b = background();
        return 0.2126 * b.getRed() + 0.7152 * b.getGreen() + 0.0722 * b.getBlue() < 115;
    }

    /** High contrast: no tints, clear outlines. */
    public static boolean plain() {
        return Boolean.TRUE.equals(Toolkit.getDefaultToolkit().getDesktopProperty("win.highContrast.on"));
    }

    private static Color color(String key, Color fallback) {
        Color c = UIManager.getColor(key);
        return c == null ? fallback : new Color(c.getRGB());
    }

    public static Color mix(Color a, Color b, double t) {
        return new Color((int) Math.round(a.getRed() + (b.getRed() - a.getRed()) * t),
                (int) Math.round(a.getGreen() + (b.getGreen() - a.getGreen()) * t),
                (int) Math.round(a.getBlue() + (b.getBlue() - a.getBlue()) * t));
    }

    // ---- shapes

    public static Graphics2D smooth(Graphics g) {
        Graphics2D g2 = (Graphics2D) g.create();
        if (Toolkit.getDefaultToolkit().getDesktopProperty("awt.font.desktophints") instanceof Map<?, ?> hints) {
            g2.addRenderingHints(hints);
        }
        g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
        g2.setRenderingHint(RenderingHints.KEY_STROKE_CONTROL, RenderingHints.VALUE_STROKE_PURE);
        return g2;
    }

    public static RoundRectangle2D round(double x, double y, double w, double h, double corner) {
        return new RoundRectangle2D.Double(x, y, w, h, corner, corner);
    }

    public static void ring(Graphics2D g, Component c, Color color, double width, double corner) {
        g.setColor(color);
        g.setStroke(new BasicStroke((float) width));
        g.draw(round(width / 2, width / 2, c.getWidth() - width, c.getHeight() - width, corner));
    }

    /** Corners of cards. */
    public static final double ROUND = 12;
    public static final Color RED = new Color(0xcf4a43);

    /** A surface with round corners. */
    public static class Card extends JPanel {
        private static final long serialVersionUID = 1L;

        public Card(java.awt.LayoutManager layout) {
            super(layout);
            setOpaque(false);
        }

        @Override
        protected void paintComponent(Graphics g) {
            Graphics2D g2 = smooth(g);
            g2.setColor(card());
            g2.fill(round(0.5, 0.5, getWidth() - 1, getHeight() - 1, ROUND));
            ring(g2, this, line(), 1, ROUND);
            g2.dispose();
        }
    }

    // ---- controls

    /** On or off, with its text beside it. */
    public static final class Toggle extends javax.swing.JCheckBox {
        private static final long serialVersionUID = 1L;

        public Toggle(String text, boolean on) {
            super(text, on);
            setOpaque(false);
            setFocusPainted(false);
            setForeground(text());
            setIconTextGap(10);
            setBorder(BorderFactory.createEmptyBorder(3, 0, 3, 0));
            setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
            setIcon(new javax.swing.Icon() {
                @Override
                public int getIconWidth() {
                    return 32;
                }

                @Override
                public int getIconHeight() {
                    return 18;
                }

                @Override
                public void paintIcon(Component c, Graphics g, int x, int y) {
                    Graphics2D g2 = smooth(g);
                    g2.setColor(mix(isSelected() ? highlight() : mix(card(), text(), 0.28), card(), isEnabled() ? 0 : 0.55));
                    g2.fill(round(x, y, 32, 18, 18));
                    g2.setColor(Color.WHITE);
                    g2.fill(new Ellipse2D.Double(x + (isSelected() ? 16 : 2), y + 2, 14, 14));
                    if (isFocusOwner()) {
                        g2.setColor(mix(highlight(), text(), 0.4));
                        g2.setStroke(new BasicStroke(1.6f));
                        g2.draw(round(x + 0.8, y + 0.8, 30.4, 16.4, 16));
                    }
                    g2.dispose();
                }
            });
        }

        @Override
        public void updateUI() {
            setUI(new javax.swing.plaf.basic.BasicCheckBoxUI());
        }
    }

    /** A flat list to choose from. */
    public static final class Choice<T> extends JComboBox<T> {
        private static final long serialVersionUID = 1L;

        @SafeVarargs
        @SuppressWarnings("varargs")
        public Choice(T... all) {
            super(all);
            setOpaque(false);
            setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
            setMaximumRowCount(14);
            setRenderer(named(String::valueOf));
        }

        private DefaultListCellRenderer named(java.util.function.Function<Object, String> name) {
            return new DefaultListCellRenderer() {
                private static final long serialVersionUID = 1L;

                @Override
                public Component getListCellRendererComponent(JList<?> list, Object value, int index, boolean on, boolean focus) {
                    super.getListCellRendererComponent(list, value == null ? "" : name.apply(value), index, on, false);
                    setOpaque(index >= 0);
                    setBackground(on ? mix(card(), highlight(), 0.3) : card());
                    setForeground(Choice.this.isEnabled() ? text() : mix(card(), text(), 0.45));
                    setBorder(BorderFactory.createEmptyBorder(index < 0 ? 0 : 5, index < 0 ? 0 : 10, index < 0 ? 0 : 5, 10));
                    return this;
                }
            };
        }

        /** Shows the values like this. */
        @SuppressWarnings("unchecked")
        public Choice<T> as(java.util.function.Function<T, String> name) {
            setRenderer(named(v -> name.apply((T) v)));
            return this;
        }

        @Override
        public void updateUI() {
            setUI(new BasicComboBoxUI() {
                @Override
                protected JButton createArrowButton() {
                    JButton b = new JButton() {
                        private static final long serialVersionUID = 1L;

                        @Override
                        public void paint(Graphics g) {
                            Graphics2D g2 = smooth(g);
                            g2.setColor(quiet());
                            g2.setStroke(new BasicStroke(1.6f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
                            int x = getWidth() / 2;
                            int y = getHeight() / 2;
                            g2.drawPolyline(new int[] {x - 4, x, x + 4}, new int[] {y - 2, y + 2, y - 2}, 3);
                            g2.dispose();
                        }
                    };
                    b.setBorder(null);
                    b.setFocusable(false);
                    b.setPreferredSize(new Dimension(22, 16));
                    return b;
                }

                @Override
                public void paintCurrentValueBackground(Graphics g, Rectangle at, boolean focus) {
                    // below, with round corners
                }
            });
            setBorder(new FieldBorder());
        }

        @Override
        protected void paintComponent(Graphics g) {
            Graphics2D g2 = smooth(g);
            g2.setColor(card());
            g2.fill(round(0.5, 0.5, getWidth() - 1, getHeight() - 1, CORNER));
            g2.dispose();
            super.paintComponent(g);
        }
    }

    /** A flat button; the main one is filled with the highlight colour. */
    public static final class Flat extends JButton {
        private static final long serialVersionUID = 1L;
        private final boolean main;
        private Color color; // of the main one, null: the highlight colour

        /** @param color what the main one is filled with instead */
        public Flat(String text, boolean main, Color color, Runnable action) {
            this(text, main, action);
            this.color = color;
        }

        private Color fill() {
            return color == null ? highlight() : color;
        }

        public Flat(String text, boolean main, Runnable action) {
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
            setUI(new BasicButtonUI() {
                @Override
                protected void paintText(Graphics g, javax.swing.AbstractButton b, java.awt.Rectangle at, String text) {
                    if (b.isEnabled()) {
                        super.paintText(g, b, at, text);
                    } else { // the usual way is an engraving, hardly readable on dark colours
                        g.setColor(mix(card(), text(), 0.4));
                        g.drawString(text, at.x, at.y + g.getFontMetrics().getAscent());
                    }
                }
            });
            setBorder(BorderFactory.createEmptyBorder(5, 12, 5, 12));
        }

        @Override
        public Color getForeground() {
            if (!main) {
                return isEnabled() ? text() : quiet();
            }
            Color h = fill();
            return 0.2126 * h.getRed() + 0.7152 * h.getGreen() + 0.0722 * h.getBlue() < 160 ? Color.WHITE : Color.BLACK;
        }

        @Override
        protected void paintComponent(Graphics g) {
            Graphics2D g2 = smooth(g);
            Color fill = main && isEnabled() ? fill() : card();
            if (getModel().isPressed()) {
                fill = mix(fill, text(), 0.2);
            } else if (getModel().isRollover()) {
                fill = main ? mix(fill, Color.WHITE, 0.15) : mix(fill, text(), 0.08);
            }
            g2.setColor(fill);
            g2.fill(round(0.5, 0.5, getWidth() - 1, getHeight() - 1, CORNER));
            if (!main || !isEnabled() || isFocusOwner() || plain()) {
                ring(g2, this, isFocusOwner() ? main ? text() : highlight() : line(), isFocusOwner() ? 1.6 : 1, CORNER);
            }
            g2.dispose();
            super.paintComponent(g);
        }
    }

    /** A thin slider with a round knob. */
    public static final class Slim extends JSlider {
        private static final long serialVersionUID = 1L;

        private final boolean over;

        public Slim(int min, int max, int value) {
            this(min, max, value, false);
        }

        /** @param over a white one, over a video */
        public Slim(int min, int max, int value, boolean over) {
            super(min, max, Math.max(min, Math.min(max, value)));
            this.over = over;
            setOpaque(false);
            setFocusable(true);
        }

        @Override
        public Dimension getPreferredSize() {
            return new Dimension(90, 22);
        }

        @Override
        public Dimension getMinimumSize() {
            return new Dimension(50, 22);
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
                                slider.setValue(valueForXPosition(e.getX()));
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
                    double y = trackRect.getCenterY() - 2;
                    g2.setColor(over ? new Color(255, 255, 255, 80) : line());
                    g2.fill(round(trackRect.x, y, trackRect.width, 4, 4));
                    g2.setColor(over ? Color.WHITE : highlight());
                    g2.fill(round(trackRect.x, y, Math.max(0, thumbRect.getCenterX() - trackRect.x), 4, 4));
                    g2.dispose();
                }

                @Override
                public void paintThumb(Graphics g) {
                    Graphics2D g2 = smooth(g);
                    Ellipse2D knob = new Ellipse2D.Double(thumbRect.x + 1, thumbRect.y + 1, thumbRect.width - 2, thumbRect.height - 2);
                    g2.setColor(dark() && !over ? text() : Color.WHITE);
                    g2.fill(knob);
                    if (over && !slider.isFocusOwner()) {
                        g2.dispose();
                        return;
                    }
                    g2.setColor(slider.isFocusOwner() ? highlight() : mix(background(), Color.BLACK, 0.4));
                    g2.setStroke(new BasicStroke(slider.isFocusOwner() ? 2f : 1f));
                    g2.draw(knob);
                    g2.dispose();
                }
            });
        }
    }

    /** A thin scroll bar without arrows. */
    public static void slimScrollBar(JScrollBar bar) {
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
    public static final class FieldBorder extends AbstractBorder {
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

    public static Font bold(Component c) {
        return c.getFont().deriveFont(Font.BOLD);
    }

    public static Font small(Component c) {
        return c.getFont().deriveFont(c.getFont().getSize2D() * 0.92f);
    }

}
