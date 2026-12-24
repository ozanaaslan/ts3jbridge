package com.github.ozanaaslan.ts3jbridge.qt;

import io.qt.widgets.QDockWidget;
import io.qt.widgets.QWidget;

/**
 * Dock for a module panel; reports when the user closes it. The dock's close button only hides
 * the dock (no Close event), so an explicit hide that ts3jbridge did not cause counts as closing.
 * Hiding because the main window is minimised does not: {@link #isHidden()} stays false then.
 */
final class PanelDock extends QDockWidget {

    private final Runnable onUserClose;
    private boolean hiddenByUs;

    PanelDock(String title, QWidget parent, Runnable onUserClose) {
        super(title, parent);
        this.onUserClose = onUserClose;
        // The close button only hides the dock; event() overrides do not see that reliably here.
        visibilityChanged.connect(Slots.accept(this::onVisibilityChanged));
    }

    private void onVisibilityChanged(Boolean visible) {
        if (visible) {
            hiddenByUs = false;
        } else if (isHidden() && !hiddenByUs) {
            // Dragging it out of the window also hides it, for a moment. Removing it then crashes the client.
            QtThread.post(this, () -> {
                if (isHidden() && !hiddenByUs) {
                    onUserClose.run();
                }
            });
        }
    }

    /** Shows or hides without reporting it as the user closing the dock. */
    void setVisibleQuietly(boolean visible) {
        hiddenByUs = !visible;
        setVisible(visible);
    }
}
