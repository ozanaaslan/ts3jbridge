package dev.tsjava.runtime.ui;

import dev.tsjava.api.log.Logger;
import dev.tsjava.api.ui.Ui;

/** Implementation behind {@link Ui}: the Qt layer, or {@link SwingUiProvider} as fallback. */
public interface UiProvider {

    /** A {@link Ui} whose additions belong to {@code owner} (a module id, or "tsjava"). */
    Ui forOwner(String owner, Logger logger);

    /** Draws these widgets in the info area. Without the Qt layer they stay invisible. */
    default void showWidgets(dev.tsjava.runtime.widget.WidgetRegistry widgets) {}

    /** Starts or ends moving widgets around with the mouse. */
    default void editWidgets() {}

    /** Removes everything {@code owner} added. Any thread; does not wait. */
    void removeOwner(String owner);

    /** Removes everything and releases resources. Waits (bounded) for the removal to finish. */
    void shutdown();

    boolean isAvailable();

    /** One line for diagnostics, e.g. "Qt 5.15.2 via QtJambi 5.15.24". */
    String describe();
}
