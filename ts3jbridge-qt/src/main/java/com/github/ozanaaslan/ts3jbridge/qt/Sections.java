package com.github.ozanaaslan.ts3jbridge.qt;

import com.github.ozanaaslan.ts3jbridge.api.ui.Placement;
import com.github.ozanaaslan.ts3jbridge.api.ui.Section;
import io.qt.widgets.QAction;
import io.qt.widgets.QBoxLayout;
import io.qt.widgets.QGridLayout;
import io.qt.widgets.QLayout;
import io.qt.widgets.QMainWindow;
import io.qt.widgets.QSplitter;
import io.qt.widgets.QStatusBar;
import io.qt.widgets.QTabWidget;
import io.qt.widgets.QToolBar;
import io.qt.widgets.QWidget;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Function;

/**
 * Finds the named parts of the TeamSpeak 3 main window (by the client's
 * Qt objectNames and class names) and places widgets next to them. UI thread only.
 */
final class Sections {

    private Sections() {}

    /** Result of placing a widget: how to take it out again (besides deleting it). */
    record Placed(QWidget host, Runnable undo) {}

    static QToolBar toolBar(QMainWindow main) {
        for (QToolBar tb : main.findChildren(QToolBar.class)) {
            if (tb.parentWidget() == main) {
                return tb;
            }
        }
        throw new IllegalStateException("main toolbar not found");
    }

    static QWidget named(QWidget root, String objectName) {
        QWidget w = root.findChild(QWidget.class, objectName);
        if (w == null) {
            throw new IllegalStateException("'" + objectName + "' not found in the TeamSpeak window (client version changed?)");
        }
        return w;
    }

    /** The server view widgets, one per server tab ({@code ServerViewManager} pages). */
    static List<QWidget> serverViews(QMainWindow main) {
        List<QWidget> out = new ArrayList<>();
        QTabWidget manager = serverViewManager(main);
        if (manager != null) {
            for (int i = 0; i < manager.count(); i++) {
                QWidget page = manager.widget(i);
                if (page != null && page.property("scHandlerID") != null) { // not the tab of a module
                    out.add(page);
                }
            }
        }
        return out;
    }

    /** Marks the pages of modules that look like those of a server. */
    static final String OWN = "ts3jbridgePage";

    /** The server views, and the pages of modules that are built like them. */
    static List<QWidget> infoViews(QMainWindow main) {
        List<QWidget> out = serverViews(main);
        QTabWidget manager = serverViewManager(main);
        for (int i = 0; manager != null && i < manager.count(); i++) {
            if (manager.widget(i) != null && Boolean.TRUE.equals(manager.widget(i).property(OWN))) {
                out.add(manager.widget(i));
            }
        }
        return out;
    }

    /** The connection ID of a server view, 0 if unknown. */
    static long connection(QWidget serverView) {
        return serverView.property("scHandlerID") instanceof Number n ? n.longValue() : 0;
    }

    static QTabWidget serverViewManager(QMainWindow main) {
        for (QTabWidget tw : main.findChildren(QTabWidget.class)) {
            if ("ServerViewManager".equals(tw.metaObject().className()) || "ServerViewManager".equals(tw.objectName())) {
                return tw;
            }
        }
        return null;
    }

    /**
     * Creates a host via {@code factory(parent)} and places it. For per-server-tab sections
     * {@code serverView} is the tab's view, otherwise null.
     */
    static Placed place(QMainWindow main, Section section, Placement placement, QWidget serverView, String title,
                        Function<QWidget, QWidget> factory) {
        switch (section) {
            case TOOL_BAR -> {
                QToolBar tb = toolBar(main);
                QWidget host = factory.apply(tb);
                List<QAction> actions = tb.actions();
                QAction a = placement == Placement.BEFORE && !actions.isEmpty() ? tb.insertWidget(actions.get(0), host) : tb.addWidget(host);
                return new Placed(host, () -> tb.removeAction(a));
            }
            case STATUS_BAR -> {
                QStatusBar sb = main.statusBar();
                QWidget host = factory.apply(sb);
                if (placement == Placement.BEFORE) {
                    sb.addWidget(host);
                } else {
                    sb.addPermanentWidget(host);
                }
                return new Placed(host, () -> sb.removeWidget(host));
            }
            case CHAT_TABS -> {
                QWidget w = named(main, "ChatTabWidget");
                if (placement == Placement.TAB && w instanceof QTabWidget tabs) {
                    QWidget host = factory.apply(tabs);
                    tabs.addTab(host, title);
                    return new Placed(host, () -> {
                        int i = tabs.indexOf(host);
                        if (i >= 0) {
                            tabs.removeTab(i);
                        }
                    });
                }
                return nextTo(w, placement, factory);
            }
            case CHAT -> {
                return nextTo(named(main, "MainWindowChatWidget"), placement, factory);
            }
            case CHAT_INPUT -> {
                return nextTo(named(main, "ChatLineEdit"), placement, factory);
            }
            case SERVER_TABS -> {
                QTabWidget tabs = placement == Placement.TAB ? serverViewManager(main) : null;
                if (tabs != null) {
                    QWidget host = factory.apply(tabs);
                    tabs.addTab(host, title);
                    tabs.tabBar().show(); // TeamSpeak hides it while there is only one server
                    return new Placed(host, () -> {
                        int i = QtUiProvider.alive(tabs) ? tabs.indexOf(host) : -1;
                        if (i >= 0) {
                            tabs.removeTab(i);
                            tabs.tabBar().setVisible(tabs.count() > 1);
                        }
                    });
                }
                return nextTo(named(main, "MainWindowServerTabsWidget"), placement, factory);
            }
            case CHANNEL_TREE -> {
                return stacked(serverView, named(serverView, "ServerTreeView"), placement, factory);
            }
            case INFO_PANEL -> {
                return stacked(serverView, named(serverView, "InfoFrame"), placement, factory);
            }
            default -> throw new IllegalArgumentException(section.name());
        }
    }

    /** Above (BEFORE) or below the widget inside its own container; the server view splitter if that has no layout. */
    private static Placed stacked(QWidget serverView, QWidget target, Placement placement, Function<QWidget, QWidget> factory) {
        if (target.parentWidget() != serverView && target.parentWidget() != null && target.parentWidget().layout() != null) {
            return nextTo(target, placement, factory);
        }
        return nextTo(directChild(serverView, target), placement, factory);
    }

    /** The ancestor of {@code w} that is a direct child of {@code root}. */
    private static QWidget directChild(QWidget root, QWidget w) {
        QWidget current = w;
        while (current.parentWidget() != null && current.parentWidget() != root) {
            current = current.parentWidget();
        }
        return current.parentWidget() == root ? current : w;
    }

    /** Inserts a new widget before/after {@code target} in its splitter or layout. */
    private static Placed nextTo(QWidget target, Placement placement, Function<QWidget, QWidget> factory) {
        QWidget parent = target.parentWidget();
        if (parent == null) {
            throw new IllegalStateException(target.metaObject().className() + " has no parent to insert into");
        }
        boolean after = placement != Placement.BEFORE;
        if (parent instanceof QSplitter splitter) {
            QWidget host = factory.apply(splitter);
            splitter.insertWidget(splitter.indexOf(target) + (after ? 1 : 0), host);
            return new Placed(host, () -> {});
        }
        QLayout layout = parent.layout();
        if (layout instanceof QBoxLayout box) {
            QWidget host = factory.apply(parent);
            box.insertWidget(box.indexOf(target) + (after ? 1 : 0), host);
            return new Placed(host, () -> {});
        }
        if (layout instanceof QGridLayout grid) {
            QWidget host = factory.apply(parent);
            grid.addWidget(host, grid.rowCount(), 0, 1, Math.max(1, grid.columnCount()));
            return new Placed(host, () -> {});
        }
        throw new IllegalStateException("cannot insert next to " + target.metaObject().className()
                + " (container " + parent.metaObject().className() + " has no supported layout)");
    }
}
