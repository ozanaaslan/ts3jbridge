package com.github.ozanaaslan.ts3jbridge.qt;

import com.github.ozanaaslan.ts3jbridge.runtime.widget.Grid;
import com.github.ozanaaslan.ts3jbridge.runtime.widget.Grid.Cell;
import com.github.ozanaaslan.ts3jbridge.runtime.widget.WidgetRegistry;
import com.github.ozanaaslan.ts3jbridge.runtime.widget.WidgetRegistry.Slot;
import io.qt.core.QEvent;
import io.qt.core.QObject;
import io.qt.core.QPoint;
import io.qt.core.Qt;
import io.qt.gui.QCursor;
import io.qt.gui.QMouseEvent;
import io.qt.widgets.QFrame;
import io.qt.widgets.QHBoxLayout;
import io.qt.widgets.QLabel;
import io.qt.widgets.QMenu;
import io.qt.widgets.QPushButton;
import io.qt.widgets.QScrollArea;
import io.qt.widgets.QSizePolicy;
import io.qt.widgets.QVBoxLayout;
import io.qt.widgets.QWidget;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** The widget area of one server tab: draws the registry's widgets in the {@link Grid} and lets the user move them. UI thread. */
final class WidgetBoard extends QWidget {

    /** Height of a grid row. Small, so that automatic heights leave no visible gaps. */
    static final int ROW = 8;
    private static final int GAP = 4;
    private static final int GRIP = 14;

    private final WidgetRegistry registry;
    private final Runnable toggleEdit;
    private final QWidget header = new QWidget();
    private final QScrollArea scroll = new QScrollArea();
    private final Canvas canvas = new Canvas();
    private final Map<String, Frame> frames = new LinkedHashMap<>();
    private final QObject parentWatcher;
    private Map<String, Cell> arranged = new LinkedHashMap<>();
    private boolean editing;
    private boolean arranging;

    WidgetBoard(QWidget parent, WidgetRegistry registry, Runnable toggleEdit) {
        super(parent);
        this.registry = registry;
        this.toggleEdit = toggleEdit;
        setObjectName("Ts3jbridgeWidgetBoard");
        setSizePolicy(QSizePolicy.Policy.Preferred, QSizePolicy.Policy.Fixed);
        QVBoxLayout layout = new QVBoxLayout(this);
        layout.setContentsMargins(0, 0, 0, 0);
        layout.setSpacing(2);
        buildHeader();
        layout.addWidget(header);
        layout.addWidget(scroll);
        scroll.setFrameShape(QFrame.Shape.NoFrame);
        scroll.setHorizontalScrollBarPolicy(Qt.ScrollBarPolicy.ScrollBarAlwaysOff);
        scroll.setWidgetResizable(true);
        scroll.setMinimumSize(10, 10);
        scroll.setWidget(canvas);
        header.hide();
        // The board may use part of the info area's height, which changes with the window.
        parentWatcher = new QObject() {
            @Override
            public boolean eventFilter(QObject watched, QEvent event) {
                if (event.type() == QEvent.Type.Resize) {
                    QtThread.post(WidgetBoard.this, WidgetBoard.this::fitHeight);
                }
                return false;
            }
        };
        parent.installEventFilter(parentWatcher);
    }

    /** Undoes what is outside this widget. */
    void detach() {
        QWidget parent = parentWidget();
        if (QtUiProvider.alive(parent)) {
            parent.removeEventFilter(parentWatcher);
        }
        parentWatcher.dispose();
    }

    private void buildHeader() {
        QHBoxLayout h = new QHBoxLayout(header);
        h.setContentsMargins(2, 2, 2, 2);
        h.setSpacing(2);
        QPushButton options = new QPushButton("Widgets \u25BE");
        options.setMinimumWidth(10);
        options.clicked.connect(Slots.run(() -> menu(options.mapToGlobal(new QPoint(0, options.height())))));
        QPushButton done = new QPushButton("Done");
        done.setObjectName("Ts3jbridgeWidgetsDone");
        done.setMinimumWidth(10);
        done.clicked.connect(Slots.run(toggleEdit));
        h.addWidget(options);
        h.addWidget(done);
    }

    /** Which widgets are shown, and where the area is. */
    private void menu(QPoint at) {
        QMenu menu = new QMenu(this);
        if (!editing) {
            menu.addAction("Edit widgets").triggered.connect(Slots.run(toggleEdit));
            menu.addSeparator();
        }
        for (Slot s : registry.all()) {
            var a = menu.addAction(s.title().replace("&", "&&"));
            a.setCheckable(true);
            a.setChecked(!registry.isHidden(s));
            a.triggered.connect(Slots.run(() -> registry.setHidden(s, !registry.isHidden(s))));
        }
        menu.addSeparator();
        menu.addAction(registry.isAbove() ? "Move below the info text" : "Move above the info text")
                .triggered.connect(Slots.run(() -> registry.setAbove(!registry.isAbove())));
        menu.addAction("Reset positions").triggered.connect(Slots.run(registry::resetPlacement));
        menu.setAttribute(Qt.WidgetAttribute.WA_DeleteOnClose);
        menu.popup(at);
    }

    void setEditing(boolean editing) {
        this.editing = editing;
        header.setVisible(editing);
        refresh();
    }

    /** Shows the registry's present state. */
    void refresh() {
        Map<Slot, Cell> visible = registry.visible();
        List<String> gone = new ArrayList<>(frames.keySet());
        for (Slot s : visible.keySet()) {
            Frame f = frames.get(s.key());
            if (f != null && f.slot != s) { // the module was reloaded
                f.discard();
                f = null;
            }
            if (f == null) {
                f = new Frame(s);
                frames.put(s.key(), f);
            }
            gone.remove(s.key());
            f.show(editing);
        }
        for (String key : gone) {
            frames.remove(key).discard();
        }
        // Someone dragging right now keeps their picture until the mouse is released.
        if (frames.values().stream().noneMatch(f -> f.cover.dragging)) {
            arrange(visible);
        }
        setVisible(!frames.isEmpty() || editing);
    }

    private void arrange(Map<Slot, Cell> visible) {
        Map<String, Cell> cells = new LinkedHashMap<>();
        visible.forEach((slot, c) -> {
            int needed = frames.get(slot.key()).neededRows(pixelWidth(c.width()));
            cells.put(slot.key(), new Cell(c.column(), c.row(), c.width(), c.height() == 0 ? needed : c.height()));
        });
        arranged = Grid.arrange(cells);
        apply(arranged, null);
    }

    private double columnWidth() {
        return Math.max(1, canvas.width()) / (double) Grid.COLUMNS;
    }

    private int pixelWidth(int columns) {
        return Math.max(10, (int) Math.round(columns * columnWidth()) - GAP);
    }

    private void apply(Map<String, Cell> cells, String except) {
        if (arranging) {
            return;
        }
        arranging = true;
        try {
            cells.forEach((key, c) -> {
                Frame f = frames.get(key);
                if (f != null && !key.equals(except)) {
                    f.box.setGeometry((int) Math.round(c.column() * columnWidth()) + GAP / 2, c.row() * ROW + GAP / 2,
                            pixelWidth(c.width()), c.height() * ROW - GAP);
                }
            });
            canvas.setMinimumHeight(Grid.rows(cells) * ROW);
            fitHeight();
        } finally {
            arranging = false;
        }
    }

    /** As high as the widgets need, but at most 70% of the info area; the rest is scrolled. */
    private void fitHeight() {
        QWidget parent = parentWidget();
        if (parent == null) {
            return;
        }
        int top = header.isHidden() ? 0 : header.sizeHint().height() + 2;
        int wanted = top + Math.max(editing ? 40 : 0, canvas.minimumHeight());
        int height = Math.max(20, Math.min(wanted, parent.height() * 7 / 10));
        if (minimumHeight() != height || maximumHeight() != height) {
            setFixedHeight(height);
        }
    }

    /** The surface the widgets lie on. */
    private final class Canvas extends QWidget {
        private int lastWidth = -1;

        @Override
        public boolean event(QEvent event) {
            boolean result = super.event(event);
            if (event.type() == QEvent.Type.Resize && width() != lastWidth) {
                lastWidth = width();
                QtThread.post(WidgetBoard.this, WidgetBoard.this::refresh);
            } else if (event.type() == QEvent.Type.MouseButtonPress && event instanceof QMouseEvent m
                    && m.button() == Qt.MouseButton.RightButton) {
                menu(m.globalPos());
                return true;
            }
            return result;
        }
    }

    /** One widget: its title, its content, and in edit mode a cover that takes the mouse. */
    private final class Frame {
        private final Slot slot;
        private final QFrame box = new QFrame(canvas);
        private final QVBoxLayout layout = new QVBoxLayout(box);
        private final Cover cover;
        private ElementViews.View view;

        Frame(Slot slot) {
            this.slot = slot;
            box.setObjectName("Ts3jbridgeWidget");
            box.setFrameShape(QFrame.Shape.StyledPanel);
            layout.setContentsMargins(5, 3, 5, 5);
            layout.setSpacing(4);
            QLabel title = new QLabel(slot.title());
            title.setTextFormat(Qt.TextFormat.PlainText);
            title.setStyleSheet("font-weight: bold");
            title.setSizePolicy(QSizePolicy.Policy.Ignored, QSizePolicy.Policy.Fixed);
            layout.addWidget(title);
            cover = new Cover(this);
            box.show();
        }

        void show(boolean edit) {
            if (view == null || !view.show(slot.shown())) {
                if (view != null) {
                    layout.removeWidget(view.widget);
                    view.widget.hide();
                    view.widget.disposeLater();
                }
                view = ElementViews.create(slot, slot.shown());
                layout.addWidget(view.widget);
                layout.setAlignment(view.widget, Qt.AlignmentFlag.AlignTop);
                view.widget.show();
            }
            cover.setVisible(edit);
            cover.raise();
        }

        int neededRows(int width) {
            layout.activate();
            int h = layout.hasHeightForWidth() ? layout.totalHeightForWidth(width) : layout.totalSizeHint().height();
            return Math.max(3, (h + GAP + ROW - 1) / ROW);
        }

        void discard() {
            box.hide();
            box.disposeLater();
        }
    }

    /** Lies over a widget in edit mode: drag to move, drag the lower right corner to resize. */
    private final class Cover extends QWidget {
        private final Frame frame;
        private boolean dragging;
        private boolean resizing;
        private QPoint start;
        private Cell from;
        private int startX;
        private int startY;
        private int startW;
        private int startH;
        private Map<String, Cell> preview;

        Cover(Frame frame) {
            super(frame.box);
            this.frame = frame;
            setObjectName("Ts3jbridgeWidgetCover");
            setAttribute(Qt.WidgetAttribute.WA_StyledBackground);
            setStyleSheet("#Ts3jbridgeWidgetCover { background: rgba(80, 140, 255, 50); border: 1px dashed rgb(80, 140, 255); }"
                    + "#Ts3jbridgeWidgetGrip { background: rgb(80, 140, 255); }");
            setCursor(new QCursor(Qt.CursorShape.SizeAllCursor));
            setToolTip("Drag to move. Drag the corner to resize.");
            QWidget grip = new QWidget(this);
            grip.setObjectName("Ts3jbridgeWidgetGrip");
            grip.setAttribute(Qt.WidgetAttribute.WA_StyledBackground);
            grip.setAttribute(Qt.WidgetAttribute.WA_TransparentForMouseEvents);
            this.grip = grip;
            QObject follower = new QObject(this) {
                @Override
                public boolean eventFilter(QObject watched, QEvent event) {
                    if (event.type() == QEvent.Type.Resize) {
                        fill();
                    }
                    return false;
                }
            };
            frame.box.installEventFilter(follower);
            fill();
        }

        private final QWidget grip;

        private void fill() {
            setGeometry(0, 0, frame.box.width(), frame.box.height());
            grip.setGeometry(width() - GRIP, height() - GRIP, GRIP, GRIP);
        }

        @Override
        public boolean event(QEvent event) {
            if (event instanceof QMouseEvent m) {
                switch (event.type()) {
                    case MouseButtonPress -> {
                        if (m.button() == Qt.MouseButton.RightButton) {
                            menu(m.globalPos());
                        } else if (m.button() == Qt.MouseButton.LeftButton) {
                            begin(m);
                        }
                        return true;
                    }
                    case MouseMove -> {
                        if (dragging) {
                            dragTo(m.globalPos());
                        }
                        return true;
                    }
                    case MouseButtonRelease -> {
                        if (dragging && m.button() == Qt.MouseButton.LeftButton) {
                            end();
                        }
                        return true;
                    }
                    default -> { }
                }
            }
            return super.event(event);
        }

        private void begin(QMouseEvent m) {
            from = arranged.get(frame.slot.key());
            if (from == null) {
                return;
            }
            dragging = true;
            resizing = m.pos().x() >= width() - GRIP && m.pos().y() >= height() - GRIP;
            start = m.globalPos();
            startX = frame.box.x();
            startY = frame.box.y();
            startW = frame.box.width();
            startH = frame.box.height();
            preview = null;
            frame.box.raise();
        }

        private void dragTo(QPoint now) {
            int dx = now.x() - start.x();
            int dy = now.y() - start.y();
            Cell target;
            if (resizing) {
                int w = Math.max(20, startW + dx);
                int h = Math.max(20, startH + dy);
                frame.box.resize(Math.min(w, canvas.width() - startX), h);
                int columns = Math.min(Grid.COLUMNS - from.column(), Math.max(1, (int) Math.round((w + GAP) / columnWidth())));
                target = new Cell(from.column(), from.row(), columns, Math.max(3, Math.round((h + GAP) / (float) ROW)));
            } else {
                int x = Math.max(0, Math.min(canvas.width() - startW, startX + dx));
                int y = Math.max(0, startY + dy);
                frame.box.move(x, y);
                target = new Cell((int) Math.round(x / columnWidth()), Math.round(y / (float) ROW), from.width(), from.height());
            }
            preview = Grid.drag(arranged, frame.slot.key(), target);
            apply(preview, frame.slot.key());
        }

        private void end() {
            dragging = false;
            if (preview == null) {
                return; // only clicked
            }
            Map<Slot, Cell> chosen = registry.visible();
            Map<String, Cell> save = new LinkedHashMap<>();
            preview.forEach((key, c) -> {
                // Heights stay automatic until the user has set one.
                boolean fixed = key.equals(frame.slot.key()) && resizing && c.height() != from.height()
                        || chosen.entrySet().stream().anyMatch(e -> e.getKey().key().equals(key) && e.getValue().height() > 0);
                save.put(key, new Cell(c.column(), c.row(), c.width(), fixed ? c.height() : 0));
            });
            registry.place(save); // draws everything again
        }
    }
}
