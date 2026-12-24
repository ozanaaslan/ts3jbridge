package com.github.ozanaaslan.ts3jbridge.qt;

import io.qt.core.Qt;
import io.qt.core.QEvent;
import io.qt.widgets.QWidget;

/** Separate window for a module panel, owned by the TeamSpeak main window; reports when the user closes it. */
final class PanelWindow extends QWidget {

    private final Runnable onUserClose;

    PanelWindow(QWidget parent, Runnable onUserClose) {
        super(parent);
        this.onUserClose = onUserClose;
        setWindowFlag(Qt.WindowType.Window, true);
    }

    // Close arrives as a Close event (window X button, Alt+F4).
    @Override
    public boolean event(QEvent event) {
        boolean result = super.event(event);
        if (event.type() == QEvent.Type.Close && event.isAccepted()) {
            onUserClose.run();
        }
        return result;
    }
}
