package com.github.ozanaaslan.ts3jbridge.qt;

import io.qt.core.QEvent;
import io.qt.core.QObject;
import io.qt.widgets.QMainWindow;
import io.qt.widgets.QMenu;
import io.qt.widgets.QToolBar;
import io.qt.widgets.QToolButton;
import io.qt.widgets.QWidget;
import java.util.function.Function;

/**
 * The menu at a button of the toolbar. If TeamSpeak has none there (microphone), modules share one
 * that is there while one of them uses it. UI thread.
 */
final class ButtonMenu {

    private final Function<QToolBar, QToolButton> finder;
    private final QToolBar toolBar;
    private final QMenu menu;
    private final QObject watcher;
    private QToolButton button;
    private QToolButton.ToolButtonPopupMode before;
    private int users;

    ButtonMenu(QMainWindow main, String name, Function<QToolBar, QToolButton> finder) {
        this.finder = finder;
        toolBar = Sections.toolBar(main);
        menu = new QMenu(main);
        menu.setObjectName(name);
        watcher = new QObject() {
            @Override
            public boolean eventFilter(QObject watched, QEvent event) {
                if (event.type() == QEvent.Type.ChildAdded) { // the toolbar was rearranged
                    QtThread.later(50, toolBar, ButtonMenu.this::attach);
                }
                return false;
            }
        };
        attach();
        if (button == null) {
            menu.dispose();
            watcher.dispose();
            throw new IllegalStateException("no such button in the toolbar");
        }
        toolBar.installEventFilter(watcher);
    }

    /** TeamSpeak's own menu if there is one, otherwise ours. */
    QMenu menu() {
        QToolButton now = finder.apply(toolBar);
        return now != null && now.menu() != null ? now.menu() : menu;
    }

    void use() {
        users++;
    }

    /** Returns true if nobody uses the menu any more; it is gone then. */
    boolean release() {
        if (--users > 0) {
            return false;
        }
        if (QtUiProvider.alive(toolBar)) {
            toolBar.removeEventFilter(watcher);
        }
        watcher.dispose();
        if (before != null && QtUiProvider.alive(button)) {
            button.setMenu(null);
            button.setPopupMode(before);
        }
        button = null;
        if (QtUiProvider.alive(menu)) {
            menu.dispose();
        }
        return true;
    }

    private void attach() {
        if (!QtUiProvider.alive(menu) || QtUiProvider.alive(button) && button.menu() == menu) {
            return;
        }
        QToolButton found = finder.apply(toolBar);
        if (found == null) {
            return;
        }
        button = found;
        if (found.menu() != null) {
            before = null; // TeamSpeak's own: leave it alone
            return;
        }
        before = found.popupMode();
        found.setMenu(menu);
        found.setPopupMode(QToolButton.ToolButtonPopupMode.MenuButtonPopup);
    }

    /** By its text, or in other languages by its place: the last switch before the speaker button. */
    static QToolButton microphone(QToolBar toolBar) {
        QToolButton last = null;
        for (var action : toolBar.actions()) {
            QWidget w = toolBar.widgetForAction(action);
            if (!(w instanceof QToolButton b)) {
                continue;
            }
            if (QtUiProvider.plain(action.text()).equalsIgnoreCase("Mute Microphone")) {
                return b;
            }
            if (b.objectName().equals("SpeakerMuteButton")) {
                return last;
            }
            if (action.isCheckable() && !b.objectName().equals("AwayButton")) {
                last = b;
            }
        }
        return null;
    }

    static QToolButton speaker(QToolBar toolBar) {
        return toolBar.findChild(QToolButton.class, "SpeakerMuteButton");
    }
}
