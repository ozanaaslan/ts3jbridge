package com.github.ozanaaslan.ts3jbridge.qt;

import com.github.ozanaaslan.ts3jbridge.api.ui.ItemRow;
import io.qt.core.QAbstractItemModel;
import io.qt.core.QModelIndex;
import io.qt.core.QObject;
import io.qt.core.Qt;
import io.qt.widgets.QAbstractItemView;
import io.qt.widgets.QComboBox;
import java.util.ArrayList;
import java.util.List;

/** Reads what the client's lists, tables and trees show. UI thread. */
final class Items {

    /** Keeps a huge list from freezing the client. */
    private static final int MAX_ROWS = 20_000;
    private static final int MAX_DEPTH = 32;

    private Items() {}

    static QAbstractItemModel model(QObject o) {
        QAbstractItemModel model = null;
        if (o instanceof QAbstractItemView view) {
            model = view.model();
        } else if (o instanceof QComboBox box) {
            model = box.model();
        } else if (o instanceof QAbstractItemModel m) {
            model = m;
        }
        if (model == null) {
            throw new IllegalArgumentException(o.metaObject().className() + " shows no list, table or tree");
        }
        return model;
    }

    static List<ItemRow> read(QObject o) {
        return rows(model(o), new QModelIndex(), 0, new int[] {MAX_ROWS});
    }

    private static List<ItemRow> rows(QAbstractItemModel model, QModelIndex parent, int depth, int[] left) {
        List<ItemRow> out = new ArrayList<>();
        int rows = model.rowCount(parent);
        int columns = Math.max(1, model.columnCount(parent));
        for (int r = 0; r < rows && left[0] > 0; r++) {
            left[0]--;
            List<String> cells = new ArrayList<>(columns);
            for (int c = 0; c < columns; c++) {
                cells.add(text(model, model.index(r, c, parent)));
            }
            QModelIndex first = model.index(r, 0, parent);
            out.add(new ItemRow(List.copyOf(cells), depth < MAX_DEPTH && first != null ? rows(model, first, depth + 1, left) : List.of()));
        }
        return List.copyOf(out);
    }

    private static String text(QAbstractItemModel model, QModelIndex index) {
        Object v = index == null ? null : model.data(index, Qt.ItemDataRole.DisplayRole);
        return v == null ? "" : v.toString();
    }

    /** The first row with these texts in the first column, from the top level down; null if there is none. */
    static QModelIndex find(QAbstractItemModel model, String... path) {
        QModelIndex parent = new QModelIndex();
        for (String name : path) {
            QModelIndex found = null;
            for (int r = 0; r < model.rowCount(parent) && found == null; r++) {
                QModelIndex i = model.index(r, 0, parent);
                if (name.equals(text(model, i))) {
                    found = i;
                }
            }
            if (found == null) {
                return null;
            }
            parent = found;
        }
        return path.length == 0 ? null : parent;
    }
}
