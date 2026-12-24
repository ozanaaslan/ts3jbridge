package com.github.ozanaaslan.ts3jbridge.runtime.ui;

import com.github.ozanaaslan.ts3jbridge.api.log.Logger;
import java.awt.EventQueue;
import java.awt.Font;
import java.awt.GraphicsEnvironment;
import java.awt.SystemColor;
import java.awt.Toolkit;
import java.awt.Window;
import java.util.Arrays;
import java.util.Enumeration;
import java.util.HashSet;
import java.util.Locale;
import java.util.Set;
import javax.swing.LookAndFeel;
import javax.swing.SwingUtilities;
import javax.swing.UIDefaults;
import javax.swing.UIManager;
import javax.swing.plaf.ColorUIResource;
import javax.swing.plaf.FontUIResource;
import javax.swing.plaf.metal.MetalLookAndFeel;
import javax.swing.plaf.nimbus.NimbusLookAndFeel;

/**
 * Makes every Swing component in the client (module manager and module panels) match
 * TeamSpeak and the user's system.
 *
 * <p>The base is always the system look and feel (system colours, high contrast, font
 * scaling). When TeamSpeak's own colours differ from the system's, for example with a dark
 * skin, Swing switches to Nimbus tinted with TeamSpeak's palette instead. TeamSpeak's
 * font is used in both cases. The theme follows TeamSpeak while it runs.
 *
 * <p>{@code -Dts3jbridge.laf=} in {@code jvm.options}: {@code auto} (default), {@code system}
 * (system look, TeamSpeak font only), {@code teamspeak} (always TeamSpeak colours),
 * {@code keep} (ts3jbridge does not touch Swing), or a look-and-feel class name.
 */
public final class SwingTheme {

    /** TeamSpeak's colours (0xRRGGBB) and font, read from its Qt widgets. */
    public record Palette(int window, int windowText, int base, int alternateBase, int text, int button, int buttonText,
                          int highlight, int highlightedText, int toolTipBase, int toolTipText, int link, int disabledText,
                          String fontFamily, double fontPoints) {

        public boolean dark() {
            return luminance(window) < 0.45;
        }
    }

    private static final Object LOCK = new Object();
    private static Logger logger;
    private static Palette palette;
    private static String applied = "";
    private static final Set<Object> ourKeys = new HashSet<>();

    private SwingTheme() {}

    /** Applies the system look now (or the last known TeamSpeak palette). Any thread. */
    public static void init(Logger log) {
        synchronized (LOCK) {
            logger = log;
        }
        schedule();
    }

    /** New colours from the client; restyles open Swing windows if anything changed. Any thread. */
    public static void update(Palette p) {
        synchronized (LOCK) {
            if (p == null || p.equals(palette)) {
                return;
            }
            palette = p;
        }
        schedule();
    }

    private static String mode() {
        return System.getProperty("ts3jbridge.laf", "auto").strip();
    }

    private static void schedule() {
        if (GraphicsEnvironment.isHeadless() || "keep".equals(mode())) {
            return;
        }
        EventQueue.invokeLater(SwingTheme::applyNow);
    }

    // ---- EDT ----------------------------------------------------------------

    private static void applyNow() {
        Palette p;
        Logger log;
        synchronized (LOCK) {
            p = palette;
            log = logger;
        }
        String mode = mode();
        boolean highContrast = Boolean.TRUE.equals(Toolkit.getDefaultToolkit().getDesktopProperty("win.highContrast.on"));
        boolean tinted = p != null && !highContrast && switch (mode) {
            case "teamspeak" -> true;
            case "auto" -> !matchesSystem(p);
            default -> false;
        };
        String key = mode + '|' + highContrast + '|' + tinted + '|' + p;
        if (key.equals(applied)) {
            return;
        }
        boolean first = applied.isEmpty();
        applied = key;
        try {
            clearOurDefaults();
            if (tinted) {
                tintNimbus(p);
                UIManager.setLookAndFeel(new NimbusLookAndFeel());
            } else {
                String laf = switch (mode) {
                    case "auto", "system", "teamspeak" -> UIManager.getSystemLookAndFeelClassName();
                    default -> mode; // a class name
                };
                LookAndFeel current = UIManager.getLookAndFeel();
                if (current == null || !current.getClass().getName().equals(laf) || !first) {
                    UIManager.setLookAndFeel(laf);
                }
                if (p != null && !highContrast) {
                    selectionColors(p);
                }
            }
            if (p != null && !highContrast) {
                font(p);
            }
            if (!first) {
                for (Window w : Window.getWindows()) {
                    SwingUtilities.updateComponentTreeUI(w);
                    w.validate();
                    w.repaint();
                }
            }
            if (log != null && p != null) {
                log.info("Swing font: {} (TeamSpeak font: {} {} pt)", UIManager.getFont("Label.font"), p.fontFamily(), p.fontPoints());
            }
            if (log != null) {
                log.info("Swing look: {}{}", UIManager.getLookAndFeel().getName(),
                        p == null ? " (system)" : tinted ? " tinted with TeamSpeak's " + (p.dark() ? "dark" : "custom") + " colours"
                                : " with TeamSpeak's font" + (highContrast ? " (high contrast)" : ""));
            }
        } catch (ReflectiveOperationException | javax.swing.UnsupportedLookAndFeelException | RuntimeException e) {
            if (log != null) {
                log.warn("Could not apply the Swing look '{}': {}", mode, e.toString());
            }
            if (UIManager.getLookAndFeel() instanceof MetalLookAndFeel) {
                try {
                    UIManager.setLookAndFeel(UIManager.getSystemLookAndFeelClassName());
                } catch (Exception ignored) {
                    // stay on Metal
                }
            }
        }
    }

    /** True if TeamSpeak shows the system colours (its default skin follows the OS). */
    private static boolean matchesSystem(Palette p) {
        return close(p.window(), SystemColor.control.getRGB()) && close(p.base(), SystemColor.window.getRGB())
                && close(p.text(), SystemColor.windowText.getRGB());
    }

    private static boolean close(int a, int b) {
        return Math.abs(r(a) - r(b)) + Math.abs(g(a) - g(b)) + Math.abs(b(a) - b(b)) <= 60;
    }

    private static void put(Object key, Object value) {
        ourKeys.add(key);
        UIManager.put(key, value);
    }

    private static void clearOurDefaults() {
        for (Object key : ourKeys) {
            UIManager.put(key, null);
        }
        ourKeys.clear();
    }

    private static ColorUIResource c(int rgb) {
        return new ColorUIResource(rgb & 0xFFFFFF);
    }

    /** Nimbus derives every colour from a few base keys; set them before installing it. */
    private static void tintNimbus(Palette p) {
        boolean dark = p.dark();
        put("control", c(p.window()));
        put("nimbusBase", c(mix(p.button(), dark ? 0xFFFFFF : 0x000000, 0.25)));
        put("nimbusBlueGrey", c(p.button()));
        put("nimbusLightBackground", c(p.base()));
        put("text", c(p.text()));
        put("textForeground", c(p.text()));
        put("textBackground", c(p.highlight()));
        put("menuText", c(p.windowText()));
        put("controlText", c(p.buttonText()));
        put("infoText", c(p.toolTipText()));
        put("info", c(p.toolTipBase()));
        put("nimbusFocus", c(p.highlight()));
        put("nimbusSelectionBackground", c(p.highlight()));
        put("nimbusSelectedText", c(p.highlightedText()));
        put("nimbusSelection", c(p.highlight()));
        put("nimbusDisabledText", c(p.disabledText()));
        put("textHighlight", c(p.highlight()));
        put("textHighlightText", c(p.highlightedText()));
        put("textInactiveText", c(p.disabledText()));
        put("nimbusInfoBlue", c(p.link()));
        put("Table.alternateRowColor", c(p.alternateBase()));
        put("Table.background", c(p.base()));
        put("Table.foreground", c(p.text()));
        put("Label.foreground", c(p.windowText()));
        put("Panel.background", c(p.window()));
        put("Table.gridColor", c(mix(p.base(), p.text(), 0.15)));
        put("TableHeader.background", c(p.button()));
    }

    /** With the system look, at least take over TeamSpeak's selection colours. */
    private static void selectionColors(Palette p) {
        for (String k : new String[] {"Table", "List", "Tree", "TextField", "TextArea", "TextPane", "EditorPane", "ComboBox"}) {
            put(k + ".selectionBackground", c(p.highlight()));
            put(k + ".selectionForeground", c(p.highlightedText()));
        }
        put("Tree.selectionBorderColor", c(p.highlight()));
    }

    /** TeamSpeak's font, scaled like Swing scales system fonts (Qt points at 96 logical dpi). */
    private static void font(Palette p) {
        if (p.fontPoints() <= 0) {
            return;
        }
        int size = (int) Math.round(p.fontPoints() * 96 / 72);
        String family = installed(p.fontFamily()) ? p.fontFamily() : null;
        UIDefaults defaults = UIManager.getLookAndFeelDefaults();
        if (UIManager.getLookAndFeel() instanceof NimbusLookAndFeel) {
            Font base = defaults.getFont("defaultFont");
            if (base != null) {
                put("defaultFont", new FontUIResource(family != null ? family : base.getFamily(), base.getStyle(), size));
            }
            return;
        }
        Font label = defaults.getFont("Label.font");
        float scale = label == null || label.getSize2D() <= 0 ? 1f : size / label.getSize2D();
        for (Enumeration<Object> keys = defaults.keys(); keys.hasMoreElements(); ) {
            Object key = keys.nextElement();
            if (defaults.get(key) instanceof FontUIResource f) {
                // keep the system look's relative sizes (titles, small print)
                int s = Math.max(1, Math.round(f.getSize2D() * scale));
                put(key, new FontUIResource(family != null ? family : f.getFamily(), f.getStyle(), s));
            }
        }
    }

    private static boolean installed(String family) {
        if (family == null || family.isBlank()) {
            return false;
        }
        String want = family.toLowerCase(Locale.ROOT);
        return Arrays.stream(GraphicsEnvironment.getLocalGraphicsEnvironment().getAvailableFontFamilyNames(Locale.ROOT))
                .anyMatch(f -> f.toLowerCase(Locale.ROOT).equals(want));
    }

    // ---- colour maths -------------------------------------------------------

    private static int r(int rgb) {
        return (rgb >> 16) & 0xFF;
    }

    private static int g(int rgb) {
        return (rgb >> 8) & 0xFF;
    }

    private static int b(int rgb) {
        return rgb & 0xFF;
    }

    static double luminance(int rgb) {
        return (0.2126 * r(rgb) + 0.7152 * g(rgb) + 0.0722 * b(rgb)) / 255.0;
    }

    static int mix(int a, int b, double t) {
        return (int) Math.round(r(a) + (r(b) - r(a)) * t) << 16 | (int) Math.round(g(a) + (g(b) - g(a)) * t) << 8
                | (int) Math.round(b(a) + (b(b) - b(a)) * t);
    }
}
