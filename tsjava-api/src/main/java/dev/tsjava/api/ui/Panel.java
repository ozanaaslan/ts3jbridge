package dev.tsjava.api.ui;

/** Swing content shown inside TeamSpeak (dock, window or embedded section). */
public interface Panel {

    Panel setTitle(String title);

    Panel setVisible(boolean visible);

    /** Brings a window or dock to the front and shows it. */
    Panel show();

    /** Called on the Swing thread when the user closes the window or dock (not when the module removes it). */
    Panel onClosed(Runnable action);

    void remove();
}
