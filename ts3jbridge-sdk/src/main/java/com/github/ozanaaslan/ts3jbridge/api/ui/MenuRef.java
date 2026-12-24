package com.github.ozanaaslan.ts3jbridge.api.ui;

import java.util.function.Consumer;

/** A menu of the client's menu bar, or a submenu. */
public interface MenuRef {

    /** Adds an entry at the end of the menu. */
    UiAction addAction(String text, Runnable onClick);

    /** Adds an entry right before the entry with this visible text (or at the end if there is none). */
    UiAction insertAction(String beforeText, String text, Runnable onClick);

    /** Adds an entry with a tick box. A click changes the tick, then {@code onChange} gets the new state. */
    UiAction addCheck(String text, boolean checked, Consumer<Boolean> onChange);

    /** Adds a separator line; removed together with the module's other entries. */
    void addSeparator();

    /** Adds a submenu owned by the module. */
    MenuRef addSubMenu(String title);

    /** Called every time just before the menu opens (to update texts, enable entries, ...). */
    void onAboutToShow(Runnable action);
}
