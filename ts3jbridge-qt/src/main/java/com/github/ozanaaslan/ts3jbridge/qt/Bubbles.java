package com.github.ozanaaslan.ts3jbridge.qt;

import com.github.ozanaaslan.ts3jbridge.api.client.Client;
import com.github.ozanaaslan.ts3jbridge.api.log.Logger;
import io.qt.core.QAbstractItemModel;
import io.qt.core.QEvent;
import io.qt.core.QModelIndex;
import io.qt.core.QObject;
import io.qt.core.QPoint;
import io.qt.core.QRect;
import io.qt.core.Qt;
import io.qt.gui.QFontMetrics;
import io.qt.gui.QImage;
import io.qt.gui.QPalette;
import io.qt.gui.QPixmap;
import io.qt.widgets.QAbstractItemView;
import io.qt.widgets.QFrame;
import io.qt.widgets.QLabel;
import io.qt.widgets.QMainWindow;
import io.qt.widgets.QToolTip;
import io.qt.widgets.QWidget;
import java.awt.image.BufferedImage;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Small texts next to people in the channel tree. They are windows of their own above the TeamSpeak
 * window (never above other programs), because panels with Swing content would cover anything inside
 * it. UI thread.
 */
final class Bubbles {

    private static final int WIDTH = 320;
    private static final int MAX_ROWS = 5_000;
    /** Where a tree may keep the name if it paints its rows itself. */
    private static final int[] ROLES = {Qt.ItemDataRole.DisplayRole, Qt.ItemDataRole.EditRole, Qt.ItemDataRole.AccessibleTextRole,
        Qt.ItemDataRole.UserRole, Qt.ItemDataRole.UserRole + 1, Qt.ItemDataRole.UserRole + 2, Qt.ItemDataRole.UserRole + 3};

    private final QMainWindow main;
    private final Logger logger;
    private final List<Entry> entries = new ArrayList<>();
    private final QObject watcher;
    private boolean ticking;
    private boolean explained;

    Bubbles(QMainWindow main, Logger logger) {
        this.main = main;
        this.logger = logger;
        watcher = new QObject(main) {
            @Override
            public boolean eventFilter(QObject watched, QEvent event) {
                QEvent.Type type = event.type();
                if (!entries.isEmpty() && (type == QEvent.Type.Move || type == QEvent.Type.Resize || type == QEvent.Type.WindowStateChange)) {
                    place();
                }
                return false;
            }
        };
        main.installEventFilter(watcher);
    }

    Entry add(Client client) {
        Entry e = new Entry(client, false);
        entries.add(e);
        return e;
    }

    /** A picture right behind the name; texts come behind it. */
    Entry addBadge(Client client) {
        Entry e = new Entry(client, true);
        entries.add(e);
        return e;
    }

    /** Scrolling, joining, opening channels: looking ten times a second is simpler than following it all. */
    private void tick() {
        if (entries.isEmpty() || !QtUiProvider.alive(main)) {
            ticking = false;
            return;
        }
        place();
        QtThread.later(100, main, this::tick);
    }

    private void place() {
        QAbstractItemView tree = main.isVisible() && !main.isMinimized() ? tree() : null;
        List<Entry> shown = new ArrayList<>();
        List<Entry> unseen = new ArrayList<>();
        Map<Integer, Integer> behind = new HashMap<>(); // where the badges of a row end
        for (Entry e : entries) {
            if (e.badge) {
                QRect at = tree == null || e.picture == null ? null : e.find(tree);
                if (at == null) {
                    e.label.hide();
                    continue;
                }
                int left = Math.max(Math.min(at.right(), tree.viewport().width()) + 4, behind.getOrDefault(at.top(), 0));
                e.showPicture(at.height());
                e.label.move(tree.viewport().mapToGlobal(new QPoint(left, at.top() + 1)));
                behind.put(at.top(), left + e.label.width() + 3);
                if (!e.label.isVisible()) {
                    e.label.show();
                }
            }
        }
        for (Entry e : entries) {
            if (e.badge) {
                continue;
            }
            QRect at = tree == null || e.text.isEmpty() ? null : e.find(tree);
            if (tree == null || e.text.isEmpty() || e.name.isEmpty()) {
                e.label.hide();
            } else if (at == null) {
                unseen.add(e);
            } else {
                e.show(e.text);
                e.label.move(tree.viewport().mapToGlobal(new QPoint(Math.max(Math.min(at.right(), tree.viewport().width()) + 8, behind.getOrDefault(at.top(), 0)), at.top())));
                shown.add(e);
            }
        }
        int bottom = tree == null ? 0 : tree.viewport().height() - 4;
        for (Entry e : unseen) { // in a closed channel or scrolled away: at the bottom, with the name
            e.show(e.name + ": " + e.text);
            bottom -= e.label.height() + 2;
            e.label.move(tree.viewport().mapToGlobal(new QPoint(4, bottom)));
            if (!e.label.isVisible()) {
                e.label.show();
            }
        }
        shown.sort(Comparator.comparingInt(e -> e.label.y()));
        int free = Integer.MIN_VALUE;
        for (Entry e : shown) { // never on top of each other
            if (e.label.y() < free) {
                e.label.move(e.label.x(), free);
            }
            free = e.label.y() + e.label.height() + 2;
            if (!e.label.isVisible()) {
                e.label.show();
            }
        }
    }

    private QAbstractItemView tree() {
        for (QWidget view : Sections.serverViews(main)) {
            if (view.isVisible() && view.findChild(QWidget.class, "ServerTreeView") instanceof QAbstractItemView tree) {
                return tree;
            }
        }
        return null;
    }

    final class Entry {
        private final Client client;
        private final QLabel label;
        private final boolean badge;
        private BufferedImage picture;
        private int drawn; // how high
        private String text = "";
        private String name = "";
        private long nameRead;
        private List<Integer> path = List.of(); // where the row was last time
        private long searched;

        Entry(Client client, boolean badge) {
            this.client = client;
            this.badge = badge;
            label = new QLabel(main);
            label.setObjectName("Ts3jbridgeBubble");
            label.setWindowFlags(Qt.WindowType.Tool, Qt.WindowType.FramelessWindowHint, Qt.WindowType.WindowTransparentForInput,
                    Qt.WindowType.WindowDoesNotAcceptFocus);
            label.setAttribute(Qt.WidgetAttribute.WA_ShowWithoutActivating, true);
            if (badge) {
                label.setAttribute(Qt.WidgetAttribute.WA_TranslucentBackground, true);
                return;
            }
            label.setTextFormat(Qt.TextFormat.PlainText);
            label.setFrameShape(QFrame.Shape.Box);
            label.setMargin(2);
            label.setAutoFillBackground(true);
            label.setPalette(QToolTip.palette());
            label.setBackgroundRole(QPalette.ColorRole.ToolTipBase);
            label.setForegroundRole(QPalette.ColorRole.ToolTipText);
        }

        void setPicture(BufferedImage value) {
            picture = value;
            drawn = 0;
            begin();
        }

        private void showPicture(int row) {
            if (drawn == row) {
                return;
            }
            drawn = row;
            double ratio = label.devicePixelRatioF();
            QPixmap p = pixmap(picture).scaledToHeight((int) Math.round((row - 2) * ratio), Qt.TransformationMode.SmoothTransformation);
            p.setDevicePixelRatio(ratio);
            label.setPixmap(p);
            label.setFixedSize((int) Math.ceil(p.width() / ratio), row - 2);
        }

        private static QPixmap pixmap(BufferedImage picture) {
            int w = picture.getWidth();
            int h = picture.getHeight();
            QImage image = new QImage(w, h, QImage.Format.Format_ARGB32);
            for (int y = 0; y < h; y++) {
                for (int x = 0; x < w; x++) {
                    image.setPixel(x, y, picture.getRGB(x, y));
                }
            }
            return QPixmap.fromImage(image);
        }

        void setText(String value) {
            if (value.equals(text)) {
                return;
            }
            text = value;
            begin();
        }

        private void begin() {
            if (!ticking) {
                ticking = true;
                tick();
            } else {
                place();
            }
        }

        private void show(String value) {
            if (value.equals(label.text())) {
                return;
            }
            QFontMetrics font = label.fontMetrics();
            label.setWordWrap(font.horizontalAdvance(value) > WIDTH);
            label.setText(value);
            if (label.wordWrap()) {
                label.setFixedWidth(WIDTH + 12);
                label.setFixedHeight(label.heightForWidth(WIDTH + 12));
            } else {
                label.setMinimumSize(0, 0);
                label.setMaximumSize(16777215, 16777215);
                label.adjustSize();
                label.setFixedSize(label.sizeHint());
            }
        }

        void remove() {
            entries.remove(this);
            if (QtUiProvider.alive(label)) {
                label.hide();
                label.disposeLater();
            }
        }

        /** Where the name is in the tree's viewport; null if it cannot be seen. */
        private QRect find(QAbstractItemView tree) {
            long now = System.nanoTime() / 1_000_000;
            if (now - nameRead > 1000) {
                nameRead = now;
                try {
                    name = client.server().isCurrent() ? client.nickname().strip() : "";
                } catch (RuntimeException gone) {
                    name = "";
                }
            }
            QAbstractItemModel model = tree.model();
            if (name.isEmpty() || model == null) {
                return null;
            }
            QModelIndex row = at(model);
            if (row == null || rank(model, row) == NONE) {
                if (now - searched < 1000) {
                    return null;
                }
                searched = now;
                row = search(model);
                if (row == null) {
                    return null;
                }
            }
            QRect rect = tree.visualRect(row);
            if (!rect.isValid() || rect.bottom() < 0 || rect.top() > tree.viewport().height()) {
                return null; // in a closed channel, or scrolled away
            }
            Object shownText = model.data(row, Qt.ItemDataRole.DisplayRole);
            String shown = shownText == null || shownText.toString().isBlank() ? name : shownText.toString();
            int width = tree.fontMetrics().horizontalAdvance(shown) + rect.height() + 6; // the icon is as wide as the row is high
            return new QRect(rect.left(), rect.top(), Math.min(width, rect.width()), rect.height());
        }

        private QModelIndex at(QAbstractItemModel model) {
            QModelIndex index = null;
            for (int r : path) {
                QModelIndex parent = index == null ? new QModelIndex() : index;
                if (r >= model.rowCount(parent)) {
                    return null;
                }
                index = model.index(r, 0, parent);
            }
            return index;
        }

        private static final int NONE = Integer.MAX_VALUE;

        /** 0: exactly the name. More: the name with something around it, such as a group. */
        private int rank(QAbstractItemModel model, QModelIndex row) {
            int best = NONE;
            for (int role : ROLES) {
                if (model.data(row, role) instanceof String s) {
                    String text = s.strip();
                    if (text.equals(name)) {
                        return 0;
                    }
                    if (contains(text, name)) {
                        best = Math.min(best, text.length());
                    }
                }
            }
            return best;
        }

        private QModelIndex search(QAbstractItemModel model) {
            int[] left = {MAX_ROWS};
            int[] best = {NONE};
            List<List<Integer>> found = new ArrayList<>(List.of(List.of()));
            search(model, new QModelIndex(), List.of(), left, best, found);
            path = found.get(0);
            if (best[0] == NONE && !explained) {
                explained = true;
                logger.info("Somebody was not found in the channel tree: {} with {}, {} rows seen", tree().metaObject().className(),
                        model.metaObject().className(), MAX_ROWS - left[0]);
            }
            return best[0] == NONE ? null : at(model);
        }

        private void search(QAbstractItemModel model, QModelIndex parent, List<Integer> above, int[] left, int[] best, List<List<Integer>> found) {
            int rows = model.rowCount(parent);
            for (int r = 0; r < rows && left[0]-- > 0 && best[0] != 0; r++) {
                QModelIndex row = model.index(r, 0, parent);
                if (row == null) {
                    continue;
                }
                List<Integer> here = new ArrayList<>(above);
                here.add(r);
                int rank = rank(model, row);
                if (rank < best[0]) {
                    best[0] = rank;
                    found.set(0, here);
                }
                if (here.size() < 32) {
                    search(model, row, here, left, best, found);
                }
            }
        }
    }

    /** Whether the name is in the text as words of its own. */
    static boolean contains(String text, String name) {
        for (int i = text.indexOf(name); i >= 0; i = text.indexOf(name, i + 1)) {
            int end = i + name.length();
            if ((i == 0 || !Character.isLetterOrDigit(text.charAt(i - 1))) && (end == text.length() || !Character.isLetterOrDigit(text.charAt(end)))) {
                return true;
            }
        }
        return false;
    }
}
