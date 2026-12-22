package dev.tsjava.qt;

import io.qt.widgets.QDockWidget;
import io.qt.widgets.QWidget;

/**
 * Dock for a module panel; reports when the user closes it. The dock's close button only hides
 * the dock (no Close event), so an explicit hide that TSJava did not cause counts as closing.
 * Hiding because the main window is minimised does not: {@link #isHidden()} stays false then.
 */
final class PanelDock extends QDockWidget {

    private final Runnable onUserClose;
    private boolean hidingOurselves;

    PanelDock(String title, QWidget parent, Runnable onUserClose) {
        super(title, parent);
        this.onUserClose = onUserClose;
        // The close button only hides the dock; event() overrides do not see that reliably here.
        visibilityChanged.connect(Slots.accept(this::onVisibilityChanged));
    }

    private void onVisibilityChanged(Boolean visible) {
        if (!visible && isHidden() && !hidingOurselves) {
            onUserClose.run();
        }
    }

    /** Shows or hides without reporting it as the user closing the dock. */
    void setVisibleQuietly(boolean visible) {
        hidingOurselves = true;
        try {
            setVisible(visible);
        } finally {
            hidingOurselves = false;
        }
    }
}
