package com.github.ozanaaslan.ts3jbridge.qt;

import com.github.ozanaaslan.ts3jbridge.api.log.Logger;
import com.github.ozanaaslan.ts3jbridge.runtime.ui.SwingTheme;
import io.qt.gui.QColor;
import io.qt.gui.QFont;
import io.qt.gui.QPalette;
import io.qt.widgets.QApplication;
import io.qt.widgets.QMainWindow;
import io.qt.widgets.QWidget;

/**
 * Reads TeamSpeak's colours and font and hands them to {@link SwingTheme}. Skins are
 * stylesheets, which Qt applies to each widget's palette, so the colours are sampled from
 * real widgets (window, channel tree, chat input). Polls cheaply to follow skin changes.
 * UI thread only.
 */
final class QtTheme {

    private static final int POLL_MS = 2000;

    private final QMainWindow main;
    private final Logger logger;
    private final io.qt.core.QTimer timer;
    private SwingTheme.Palette last;

    private QtTheme(QMainWindow main, Logger logger) {
        this.main = main;
        this.logger = logger;
        this.timer = new io.qt.core.QTimer(main);
        timer.setInterval(POLL_MS);
        timer.timeout.connect(Slots.run(this::check));
    }

    static QtTheme start(QMainWindow main, Logger logger) {
        QtTheme theme = new QtTheme(main, logger);
        theme.check();
        theme.timer.start();
        return theme;
    }

    void stop() {
        if (QtUiProvider.alive(timer)) {
            timer.stop();
            timer.dispose();
        }
    }

    private void check() {
        try {
            SwingTheme.Palette p = read();
            if (!p.equals(last)) {
                if (last == null) {
                    logger.debug("TeamSpeak palette: {}", p);
                } else {
                    logger.info("TeamSpeak's look changed; restyling Swing panels");
                }
                last = p;
                SwingTheme.update(p);
            }
        } catch (RuntimeException e) {
            logger.debug("Reading TeamSpeak's palette failed: {}", e.toString());
        }
    }

    private SwingTheme.Palette read() {
        QPalette win = main.palette();
        QWidget content = firstVisible("ServerTreeView", "ChatLineEdit");
        QPalette view = content != null ? content.palette() : win;
        QFont font = QApplication.font();
        double points = font.pointSizeF() > 0 ? font.pointSizeF() : font.pixelSize() * 72.0 / 96.0;
        return new SwingTheme.Palette(
                rgb(win.color(QPalette.ColorGroup.Active, QPalette.ColorRole.Window)),
                rgb(win.color(QPalette.ColorGroup.Active, QPalette.ColorRole.WindowText)),
                rgb(view.color(QPalette.ColorGroup.Active, QPalette.ColorRole.Base)),
                rgb(view.color(QPalette.ColorGroup.Active, QPalette.ColorRole.AlternateBase)),
                rgb(view.color(QPalette.ColorGroup.Active, QPalette.ColorRole.Text)),
                rgb(win.color(QPalette.ColorGroup.Active, QPalette.ColorRole.Button)),
                rgb(win.color(QPalette.ColorGroup.Active, QPalette.ColorRole.ButtonText)),
                rgb(view.color(QPalette.ColorGroup.Active, QPalette.ColorRole.Highlight)),
                rgb(view.color(QPalette.ColorGroup.Active, QPalette.ColorRole.HighlightedText)),
                rgb(win.color(QPalette.ColorGroup.Active, QPalette.ColorRole.ToolTipBase)),
                rgb(win.color(QPalette.ColorGroup.Active, QPalette.ColorRole.ToolTipText)),
                rgb(view.color(QPalette.ColorGroup.Active, QPalette.ColorRole.Link)),
                rgb(win.color(QPalette.ColorGroup.Disabled, QPalette.ColorRole.WindowText)),
                font.family(),
                points);
    }

    private QWidget firstVisible(String... names) {
        QWidget fallback = null;
        for (String name : names) {
            for (QWidget w : main.findChildren(QWidget.class, name)) {
                if (w.isVisible()) {
                    return w;
                }
                if (fallback == null) {
                    fallback = w;
                }
            }
        }
        return fallback;
    }

    private static int rgb(QColor c) {
        return (c.red() & 0xFF) << 16 | (c.green() & 0xFF) << 8 | (c.blue() & 0xFF);
    }
}
