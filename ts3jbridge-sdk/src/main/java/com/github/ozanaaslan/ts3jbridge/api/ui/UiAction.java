package com.github.ozanaaslan.ts3jbridge.api.ui;

/** A menu entry or toolbar button added by a module. Setters may be called from any thread. */
public interface UiAction {

    UiAction setText(String text);

    UiAction setToolTip(String toolTip);

    UiAction setEnabled(boolean enabled);

    UiAction setVisible(boolean visible);

    /** Makes the entry checkable and sets its state. */
    UiAction setChecked(boolean checked);

    /** A keyboard shortcut in Qt notation, e.g. {@code "Ctrl+Shift+J"}; active while the main window has focus. */
    UiAction setShortcut(String shortcut);

    void remove();
}
