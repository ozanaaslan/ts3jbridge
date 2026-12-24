package com.github.ozanaaslan.ts3jbridge.qt;

import com.github.ozanaaslan.ts3jbridge.api.log.Logger;
import io.qt.core.QCoreApplication;
import io.qt.core.QTimer;
import io.qt.gui.QColor;
import io.qt.gui.QPalette;
import io.qt.widgets.QApplication;
import io.qt.widgets.QStyle;
import io.qt.widgets.QStyleFactory;
import io.qt.widgets.QTabBar;
import io.qt.widgets.QWidget;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * The design "ts3jbridge_dark", chosen in TeamSpeak's own options. It is made here from the files of
 * the installed client. A stylesheet alone cannot make the buttons of the system dark without
 * replacing and moving them, so {@link DarkStyle} does that as long as this design is chosen.
 * UI thread only.
 */
final class DarkTheme {

    static final String NAME = "ts3jbridge_dark";
    private static final String MARK = "/* " + NAME + " */";
    private static final int POLL_MS = 500;
    /** Instead of the light colours that TeamSpeak's own stylesheet has. */
    private static final String MORE = """

            QLabel#OptionsHeadlineTitleLabel, QLabel#OptionsHeadlineDescriptionLabel { color: palette(window-text); }
            QLabel#appNameLabel { color: #8fa6e0; }
            QWidget#HeadlineLabel { background-color: qlineargradient(spread:pad, x1:0, y1:0, x2:0, y2:1, stop: 0 #3d4b5f, stop: 1 #2d3642); }
            com--teamspeak--ui--ServerIntegrationsWidget QWidget#ExistingServerIntegration,
            com--teamspeak--ui--ServerIntegrationsWidget QWidget#AvailableServerIntegration { background: #26384a; }
            com--teamspeak--ui--ServerIntegrationsWidget com--teamspeak--ui--IntegrationResponseWidget { background: palette(base); }
            com--teamspeak--ui--ServerIntegrationsWidget com--teamspeak--ui--IntegrationBubble { background: #26384a; }
            com--teamspeak--ui--IntegrationBubbleEditable QComboBox#IntegrationBubbleEditableComboBox { background: #26384a; }
            """;

    private final QWidget main;
    private final Logger logger;
    private final QTimer timer;
    private final TitleBars bars;
    private final Set<Long> barred = new HashSet<>();
    private String base; // null: not dark now
    private DarkStyle style;
    private QPalette usual;
    private QPalette dark;
    private int again; // the client sets the colours of its tabs a little later

    private DarkTheme(QWidget main, Logger logger) {
        this.main = main;
        this.logger = logger;
        bars = TitleBars.find(logger);
        timer = new QTimer(main);
        timer.setInterval(POLL_MS);
        timer.timeout.connect(Slots.run(this::check));
    }

    static DarkTheme start(QWidget main, Logger logger) {
        DarkTheme t = new DarkTheme(main, logger);
        t.check();
        t.timer.start();
        return t;
    }

    void stop() {
        if (QtUiProvider.alive(timer)) {
            timer.stop();
            timer.dispose();
        }
        if (base != null) {
            light(); // nothing of this program may draw after it has ended
        }
    }

    private void check() {
        try {
            // the client has a class of its own, which is not a QApplication for QtJambi
            boolean wanted = String.valueOf(QCoreApplication.instance().property("styleSheet")).contains(MARK);
            if (wanted && (base == null || !QtUiProvider.alive(style))) { // the user can choose another style, too
                dark();
            } else if (!wanted && base != null) {
                light();
            } else if (wanted && !same(QApplication.palette(), dark)) {
                colours(QApplication.palette(), dark); // the client has set its own again
            }
            if (base != null) {
                bars();
                tabs(true);
            } else if (again > 0) {
                again--;
                tabs(false);
            }
        } catch (RuntimeException e) {
            timer.stop();
            logger.warn("The dark design stopped", e);
        }
    }

    private void dark() {
        String name = usualStyle();
        QPalette now = new QPalette(QApplication.palette());
        if (usual == null) {
            usual = now;
            if (now.color(QPalette.ColorRole.Window).lightnessF() < 0.45) { // the system is dark already
                usual = QStyleFactory.create(name).standardPalette();
            }
            dark = DarkStyle.dark(usual);
        }
        base = name;
        style = new DarkStyle(name, usual);
        colours(now, dark); // the stylesheet reads them while the style is set
        QApplication.setStyle(style);
        colours(now, dark);
        logger.info("Dark design on, over the style {}", name);
    }

    private void light() {
        tabs(false);
        colours(dark, usual);
        QApplication.setStyle(QStyleFactory.create(base));
        colours(dark, usual);
        base = null;
        style = null;
        again = 3;
        usual = null;
        dark = null;
        for (QWidget w : QApplication.topLevelWidgets()) {
            if (w.isVisible() && w.isWindow() && barred.contains(w.winId())) {
                bars.dark(w.winId(), false);
            }
        }
        barred.clear();
        logger.info("Dark design off");
    }

    /** With a stylesheet Qt puts a style of its own over the usual one, which is then its child. */
    private static String usualStyle() {
        QStyle now = QApplication.style();
        List<String> known = QStyleFactory.keys();
        for (QStyle s : now.findChildren(QStyle.class)) {
            if (known.stream().anyMatch(k -> k.equalsIgnoreCase(s.objectName()))) {
                return s.objectName();
            }
        }
        return known.stream().filter(k -> k.equalsIgnoreCase(now.objectName())).findFirst().orElse(known.get(0));
    }

    private void bars() {
        if (bars == null) {
            return;
        }
        for (QWidget w : QApplication.topLevelWidgets()) {
            if (w.isVisible() && w.winId() != 0 && barred.add(w.winId())) {
                bars.dark(w.winId(), true);
            }
        }
    }

    /** The client gives its tabs a fixed colour, black or one that says that there is something new. */
    private void tabs(boolean on) {
        QColor text = (on ? dark : usual != null ? usual : QApplication.palette()).color(QPalette.ColorRole.WindowText);
        for (QTabBar bar : main.findChildren(QTabBar.class)) {
            for (int i = 0; i < bar.count(); i++) {
                QColor c = bar.tabTextColor(i);
                if (c.isValid() && (on ? c.lightnessF() < 0.45 : c.lightnessF() > 0.55)) {
                    boolean grey = c.hslSaturationF() < 0.2;
                    bar.setTabTextColor(i, grey ? text : QColor.fromHslF(c.hslHueF(), c.hslSaturationF(), on ? 0.72 : 0.4));
                }
            }
        }
    }

    /** Widgets that are open already can keep the colours of before; those get the new ones here. */
    private static void colours(QPalette before, QPalette now) {
        QPalette set = new QPalette(now);
        set.resolve((1 << QPalette.ColorRole.NColorRoles.ordinal()) - 1); // Qt only passes on what counts as set
        QApplication.setPalette(set);
        for (QWidget w : QApplication.allWidgets()) {
            if (same(w.palette(), before)) {
                w.setPalette(new QPalette()); // what it had is not its own: back to that of all
            }
        }
    }

    private static boolean same(QPalette a, QPalette b) {
        return List.of(QPalette.ColorRole.Text, QPalette.ColorRole.WindowText, QPalette.ColorRole.Base).stream()
                .allMatch(r -> rgb(a.color(QPalette.ColorGroup.Active, r)) == rgb(b.color(QPalette.ColorGroup.Active, r)));
    }

    private static int rgb(QColor c) {
        return c.red() << 16 | c.green() << 8 | c.blue();
    }

    // ---- the files

    /** Any thread. Writes the design if it is new or the client has changed its own. */
    static void write(Path client, Path config, Logger logger) {
        Path from = client.resolve("styles");
        Path to = config.resolve("styles");
        try {
            String look = Files.readString(from.resolve("default.qss"));
            String chat = Files.readString(from.resolve("default_chat.qss"));
            Path darkChat = from.resolve("default_chat_darkmode.qss"); // TeamSpeak has one, but uses it only on macOS
            Files.createDirectories(to);
            put(to.resolve(NAME + ".qss"), look(look));
            put(to.resolve(NAME + "_chat.qss"), chat + (Files.exists(darkChat) ? "\n" + Files.readString(darkChat) : "")
                    + "\n.TextMessage_UserLink, .TextMessage_OfflineLink, .TextMessage_ChannelLink, .TextMessage_ServerLink { color: #6aa9e9; }\n");
        } catch (IOException e) {
            logger.info("The dark design could not be written: {}", e.toString());
        }
    }

    static String look(String light) {
        return MARK + "\n" + light.replaceAll("(QPalette::Link\\s*=\\s*)#\\w+", "$1#6aa9e9").replaceAll("(ClientFriend\\s*=\\s*)#\\w+", "$1#4cc35a")
                .replaceAll("(ClientBlocked\\s*=\\s*)#\\w+", "$1#ff6b6b").replaceAll("(ClientRecording\\s*=\\s*)#\\w+", "$1#e58a8a") + MORE;
    }

    private static void put(Path file, String text) throws IOException {
        byte[] now = text.getBytes(StandardCharsets.UTF_8);
        if (!Files.exists(file) || !java.util.Arrays.equals(Files.readAllBytes(file), now)) {
            Files.write(file, now);
        }
    }
}
