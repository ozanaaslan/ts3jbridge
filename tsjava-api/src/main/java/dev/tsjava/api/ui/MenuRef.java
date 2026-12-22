package dev.tsjava.api.ui;

/** A menu of the client's menu bar, or a submenu. */
public interface MenuRef {

    /** Adds an entry at the end of the menu. */
    UiAction addAction(String text, Runnable onClick);

    /** Adds an entry right before the entry with this visible text (or at the end if there is none). */
    UiAction insertAction(String beforeText, String text, Runnable onClick);

    /** Adds a separator line; removed together with the module's other entries. */
    void addSeparator();

    /** Adds a submenu owned by the module. */
    MenuRef addSubMenu(String title);

    /** Called every time just before the menu opens (to update texts, enable entries, ...). */
    void onAboutToShow(Runnable action);
}
