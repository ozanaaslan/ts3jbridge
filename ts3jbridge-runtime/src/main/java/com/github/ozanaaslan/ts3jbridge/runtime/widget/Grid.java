package com.github.ozanaaslan.ts3jbridge.runtime.widget;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Arranges widgets in {@value #COLUMNS} columns. Widgets fall upwards until they touch another one,
 * so there are no gaps and no overlaps, whatever the user does.
 */
public final class Grid {

    public static final int COLUMNS = 6;

    /** Position and size in columns and rows; {@code height} 0 = as high as the content needs. */
    public record Cell(int column, int row, int width, int height) {
        public Cell {
            width = Math.max(1, Math.min(COLUMNS, width));
            column = Math.max(0, Math.min(COLUMNS - width, column));
            row = Math.max(0, row);
            height = Math.max(0, height);
        }

        boolean sharesColumn(Cell o) {
            return column < o.column + o.width && o.column < column + width;
        }
    }

    private Grid() {}

    /** @param cells wanted cells by key, with their real heights */
    public static Map<String, Cell> arrange(Map<String, Cell> cells) {
        List<String> order = new ArrayList<>(cells.keySet());
        order.sort(Comparator.<String>comparingInt(k -> cells.get(k).row).thenComparingInt(k -> cells.get(k).column));
        return stack(order, cells);
    }

    /**
     * Where everything goes if {@code key} is dragged to {@code target}. It takes the place of a
     * widget once its top edge is above that widget's middle.
     */
    public static Map<String, Cell> drag(Map<String, Cell> arranged, String key, Cell target) {
        Map<String, Cell> cells = new LinkedHashMap<>(arranged);
        cells.put(key, target);
        List<String> order = new ArrayList<>(arranged.keySet());
        order.remove(key);
        order.sort(Comparator.<String>comparingInt(k -> arranged.get(k).row).thenComparingInt(k -> arranged.get(k).column));
        int at = 0;
        while (at < order.size()) {
            Cell c = arranged.get(order.get(at));
            if (2 * target.row < 2 * c.row + c.height) {
                break;
            }
            at++;
        }
        order.add(at, key);
        return stack(order, cells);
    }

    private static Map<String, Cell> stack(List<String> order, Map<String, Cell> cells) {
        Map<String, Cell> out = new LinkedHashMap<>();
        for (String key : order) {
            Cell c = cells.get(key);
            int row = 0;
            for (Cell placed : out.values()) {
                if (placed.sharesColumn(c)) {
                    row = Math.max(row, placed.row + placed.height);
                }
            }
            out.put(key, new Cell(c.column, row, c.width, c.height));
        }
        return out;
    }

    public static int rows(Map<String, Cell> arranged) {
        return arranged.values().stream().mapToInt(c -> c.row + c.height).max().orElse(0);
    }
}
