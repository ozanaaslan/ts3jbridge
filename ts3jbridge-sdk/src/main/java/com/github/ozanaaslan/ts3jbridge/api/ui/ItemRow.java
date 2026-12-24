package com.github.ozanaaslan.ts3jbridge.api.ui;

import java.util.List;

/** One row of a list, table or tree of the client: the displayed text of each column, and the rows below it. */
public record ItemRow(List<String> cells, List<ItemRow> children) {

    /** The text of the first column. */
    public String text() {
        return cells.isEmpty() ? "" : cells.get(0);
    }
}
