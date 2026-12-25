package com.github.ozanaaslan.ts3jbridge.qt;

import com.github.ozanaaslan.ts3jbridge.api.log.Logger;
import com.github.ozanaaslan.ts3jbridge.runtime.widget.WidgetRegistry;
import io.qt.core.QEvent;
import io.qt.core.QMetaObject;
import io.qt.core.QObject;
import io.qt.widgets.QAction;
import io.qt.widgets.QBoxLayout;
import io.qt.widgets.QMainWindow;
import io.qt.widgets.QMenu;
import io.qt.widgets.QTabWidget;
import io.qt.widgets.QWidget;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicBoolean;

/** Keeps a {@link WidgetBoard} in the info area of every server tab, also those of modules. UI thread, except {@link #changed}. */
final class WidgetBoards {

    private final QMainWindow main;
    private final WidgetRegistry registry;
    private final Logger logger;
    private final Map<QWidget, WidgetBoard> boards = new IdentityHashMap<>();
    private final AtomicBoolean waiting = new AtomicBoolean();
    private QTabWidget tabs;
    private QObject watcher;
    private QMetaObject.Connection tabChanged;
    private QAction menuEntry;
    private boolean editing;
    private boolean warned;
    private boolean stopped;

    WidgetBoards(QMainWindow main, WidgetRegistry registry, Logger logger) {
        this.main = main;
        this.registry = registry;
        this.logger = logger;
    }

    void start() {
        tabs = Sections.serverViewManager(main);
        if (tabs != null) {
            tabChanged = tabs.currentChanged.connect(Slots.<Integer>accept(i -> refresh()));
            watcher = new QObject() {
                @Override
                public boolean eventFilter(QObject watched, QEvent event) {
                    if (event.type() == QEvent.Type.ChildAdded) {
                        QtThread.later(50, tabs, WidgetBoards.this::refresh);
                    }
                    return false;
                }
            };
            tabs.installEventFilter(watcher);
        }
        QMenu plugins = QtUiProvider.findMenu(main, List.of("Plugins"));
        if (plugins != null) {
            menuEntry = new QAction("Edit widgets", main);
            menuEntry.setCheckable(true);
            menuEntry.triggered.connect(Slots.run(this::toggleEdit));
            plugins.addAction(menuEntry);
        }
        registry.onChange(this::changed);
        refresh();
    }

    /** Any thread; many changes at once are drawn once. */
    private void changed() {
        if (waiting.compareAndSet(false, true)) {
            QtThread.post(main, () -> {
                waiting.set(false);
                refresh();
            });
        }
    }

    void toggleEdit() {
        editing = !editing;
        if (menuEntry != null) {
            menuEntry.setChecked(editing);
        }
        refresh();
        boards.values().forEach(b -> b.setEditing(editing));
    }

    private void refresh() {
        if (stopped) {
            return;
        }
        boards.entrySet().removeIf(e -> !QtUiProvider.alive(e.getValue()) || !QtUiProvider.alive(e.getKey()));
        if (registry.all().isEmpty() && !editing) {
            boards.values().forEach(WidgetBoard::refresh); // hides them; nothing is inserted for no widgets
            return;
        }
        for (QWidget view : Sections.infoViews(main)) {
            WidgetBoard board = boards.get(view);
            if (board == null) {
                try {
                    board = insert(view);
                } catch (RuntimeException e) {
                    if (!warned) {
                        warned = true;
                        logger.warn("Widgets cannot be shown: {}", e.getMessage());
                    }
                    continue;
                }
                boards.put(view, board);
                board.setEditing(editing);
            }
            position(view, board);
            board.refresh();
        }
    }

    private WidgetBoard insert(QWidget view) {
        QWidget info = Sections.named(view, "InfoFrame");
        QWidget area = info.parentWidget();
        if (area == null || !(area.layout() instanceof QBoxLayout || area.layout() instanceof io.qt.widgets.QGridLayout)) {
            throw new IllegalStateException("the info area is built differently in this client version");
        }
        return new WidgetBoard(area, registry, this::toggleEdit);
    }

    /** Puts the board above or below TeamSpeak's info text. */
    private void position(QWidget view, WidgetBoard board) {
        QWidget info = Sections.named(view, "InfoFrame");
        int side = registry.isAbove() ? -1 : 1;
        if (info.parentWidget().layout() instanceof QBoxLayout box) {
            int at = box.indexOf(board);
            if (at < 0 || Integer.signum(at - box.indexOf(info)) != side) {
                box.removeWidget(board);
                box.insertWidget(box.indexOf(info) + (side > 0 ? 1 : 0), board);
            }
        } else if (info.parentWidget().layout() instanceof io.qt.widgets.QGridLayout grid && grid.indexOf(board) < 0) {
            grid.addWidget(board, grid.rowCount(), 0, 1, Math.max(1, grid.columnCount())); // always below
        }
    }

    void stop() {
        stopped = true;
        if (tabChanged != null) {
            QObject.disconnect(tabChanged);
        }
        if (watcher != null) {
            if (QtUiProvider.alive(tabs)) {
                tabs.removeEventFilter(watcher);
            }
            watcher.dispose();
        }
        if (QtUiProvider.alive(menuEntry)) {
            menuEntry.dispose();
        }
        for (WidgetBoard b : boards.values()) {
            if (QtUiProvider.alive(b)) {
                b.detach();
                b.dispose();
            }
        }
        boards.clear();
    }
}
