package com.github.ozanaaslan.ts3jbridge.api.ui;

/** Swing content shown inside TeamSpeak (dock, window or embedded section). */
public interface Panel {

    Panel setTitle(String title);

    Panel setVisible(boolean visible);

    /** Brings a window, dock or tab to the front and shows it. */
    Panel show();

    /** Throws the content away and builds it anew in the same place, for example when it was not drawn properly. */
    Panel reload();

    /** Called on the Swing thread when the user closes the window or dock (not when the module removes it). */
    Panel onClosed(Runnable action);

    void remove();
}
