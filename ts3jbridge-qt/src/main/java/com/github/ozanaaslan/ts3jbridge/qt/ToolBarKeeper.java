package com.github.ozanaaslan.ts3jbridge.qt;

import io.qt.core.QEvent;
import io.qt.core.QObject;
import io.qt.widgets.QAction;
import io.qt.widgets.QToolBar;
import java.util.ArrayList;
import java.util.List;

/**
 * TeamSpeak empties its toolbar and fills it anew when another kind of tab comes to the front. Puts the buttons of the
 * modules back, in their order. UI thread only.
 */
final class ToolBarKeeper extends QObject {

    private static ToolBarKeeper current;

    private final QToolBar bar;
    private final List<QAction> actions = new ArrayList<>();
    private boolean planned;

    private ToolBarKeeper(QToolBar bar) {
        this.bar = bar;
        bar.installEventFilter(this);
    }

    static void keep(QToolBar bar, QAction action) {
        if (current == null || current.isDisposed() || current.bar != bar) {
            current = new ToolBarKeeper(bar);
        }
        current.actions.add(action);
    }

    static void forget(QAction action) {
        if (current != null && current.actions.remove(action) && current.actions.isEmpty()) {
            if (QtUiProvider.alive(current.bar)) {
                current.bar.removeEventFilter(current);
            }
            current.dispose();
            current = null;
        }
    }

    @Override
    public boolean eventFilter(QObject watched, QEvent event) {
        if (event.type() == QEvent.Type.ActionRemoved && !planned) {
            planned = true;
            QtThread.later(0, bar, this::putBack);
        }
        return false;
    }

    private void putBack() {
        planned = false;
        if (this != current || !QtUiProvider.alive(bar)) {
            return;
        }
        List<QAction> there = bar.actions();
        for (QAction a : actions) {
            if (QtUiProvider.alive(a) && !there.contains(a)) {
                bar.addAction(a);
            }
        }
    }
}
