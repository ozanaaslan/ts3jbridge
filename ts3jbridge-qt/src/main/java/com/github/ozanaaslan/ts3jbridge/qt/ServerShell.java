package com.github.ozanaaslan.ts3jbridge.qt;

import io.qt.gui.QIcon;
import io.qt.widgets.QAbstractButton;
import io.qt.widgets.QBoxLayout;
import io.qt.widgets.QMainWindow;
import io.qt.widgets.QTabBar;
import io.qt.widgets.QTabWidget;
import io.qt.widgets.QWidget;

/**
 * A server tab that the client made itself, for a connection that never comes about. Its channel tree and its info text
 * are hidden, and others are in their places; everything else in the tab stays the client's. UI thread only.
 */
final class ServerShell {

    private final QTabWidget tabs;
    final QWidget view;
    final QWidget tree; // the client's
    final QWidget info;
    private final String title;
    private final QIcon icon;
    private QWidget ourTree;
    private QWidget ourInfo;

    private ServerShell(QTabWidget tabs, QWidget view) {
        this.tabs = tabs;
        this.view = view;
        this.tree = Sections.named(view, "ServerTreeView");
        this.info = Sections.named(view, "InfoFrame");
        if (!(tree.parentWidget().layout() instanceof QBoxLayout) || !(info.parentWidget().layout() instanceof QBoxLayout)) {
            throw new IllegalStateException("The server tabs are built differently in this client version");
        }
        this.title = tabs.tabText(tabs.indexOf(view));
        this.icon = tabs.tabIcon(tabs.indexOf(view));
    }

    /** The tab of this connection, null if there is none (yet). */
    static ServerShell find(QMainWindow main, long connection) {
        for (QWidget view : Sections.serverViews(main)) {
            if (Sections.connection(view) == connection) {
                return new ServerShell(Sections.serverViewManager(main), view);
            }
        }
        return null;
    }

    void fill(QWidget newTree, QWidget newInfo) {
        ourTree = newTree;
        ourInfo = newInfo;
        swap(tree, newTree);
        swap(info, newInfo);
    }

    private static void swap(QWidget old, QWidget now) {
        QBoxLayout box = (QBoxLayout) old.parentWidget().layout();
        int at = box.indexOf(old);
        box.insertWidget(at, now, box.stretch(at));
        old.hide();
        now.show();
    }

    /** Gives the tab back as it was, and closes it if it is not the last one. */
    void leave(boolean close) {
        for (QWidget w : new QWidget[] {ourTree, ourInfo}) {
            if (QtUiProvider.alive(w)) {
                w.dispose();
            }
        }
        if (!QtUiProvider.alive(view) || !QtUiProvider.alive(tabs)) {
            return;
        }
        int i = tabs.indexOf(view);
        if (i < 0) {
            return;
        }
        tree.show();
        info.show();
        tabs.setTabText(i, title);
        tabs.setTabIcon(i, icon);
        if (close) {
            close(tabs, view);
        }
    }

    /** Clicks the X of a tab, so that the client also forgets the connection. The last tab has none and stays. */
    static void close(QTabWidget tabs, QWidget view) {
        int i = !QtUiProvider.alive(view) || !QtUiProvider.alive(tabs) || tabs.count() < 2 ? -1 : tabs.indexOf(view);
        for (QTabBar.ButtonPosition side : i < 0 ? new QTabBar.ButtonPosition[0] : QTabBar.ButtonPosition.values()) {
            if (tabs.tabBar().tabButton(i, side) instanceof QAbstractButton x) {
                x.click();
                return;
            }
        }
    }
}
