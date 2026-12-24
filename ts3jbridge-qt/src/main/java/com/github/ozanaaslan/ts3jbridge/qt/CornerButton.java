package com.github.ozanaaslan.ts3jbridge.qt;

import com.github.ozanaaslan.ts3jbridge.api.ui.UiAction;
import io.qt.core.Qt;
import io.qt.widgets.QTabWidget;
import io.qt.widgets.QToolButton;
import java.util.function.Consumer;

/** A small button beside the tabs of a chat, hidden while it has no text. */
final class CornerButton implements UiAction {

    private final Consumer<Runnable> ui; // runs it on TeamSpeak's thread, unless the tabs are gone
    private QTabWidget tabs;
    private QToolButton button;

    CornerButton(Consumer<Runnable> ui) {
        this.ui = ui;
    }

    /** UI thread. Does nothing if something is there already. */
    void start(QTabWidget where, String text, String toolTip, Runnable onClick) {
        tabs = where;
        if (tabs.cornerWidget(Qt.Corner.BottomRightCorner) != null) {
            return;
        }
        button = new QToolButton(tabs);
        button.setAutoRaise(true);
        button.setFocusPolicy(Qt.FocusPolicy.NoFocus);
        button.clicked.connect(Slots.<Boolean>accept(on -> onClick.run()));
        button.setToolTip(toolTip);
        tabs.setCornerWidget(button, Qt.Corner.BottomRightCorner);
        write(text);
    }

    boolean isThere() {
        return QtUiProvider.alive(button);
    }

    void end() {
        if (QtUiProvider.alive(tabs) && isThere()) {
            tabs.setCornerWidget(null, Qt.Corner.BottomRightCorner);
            button.dispose();
        }
        button = null;
    }

    private void write(String text) {
        button.setText(text);
        button.setVisible(!text.isEmpty());
    }

    private CornerButton on(Runnable action) {
        ui.accept(() -> {
            if (isThere()) {
                action.run();
            }
        });
        return this;
    }

    @Override
    public UiAction setText(String value) {
        return on(() -> write(value));
    }

    @Override
    public UiAction setToolTip(String value) {
        return on(() -> button.setToolTip(value));
    }

    @Override
    public UiAction setChecked(boolean checked) {
        return on(() -> {
            button.setCheckable(true);
            button.setChecked(checked);
        });
    }

    @Override
    public UiAction setShortcut(String shortcut) {
        return on(() -> button.setShortcut(shortcut));
    }

    @Override
    public UiAction setEnabled(boolean enabled) {
        return on(() -> button.setEnabled(enabled));
    }

    @Override
    public UiAction setVisible(boolean visible) {
        return on(() -> button.setVisible(visible));
    }

    @Override
    public void remove() {
        on(this::end);
    }
}
