package dev.tsjava.runtime.ui;

import dev.tsjava.api.event.Subscription;
import dev.tsjava.api.ui.ClientAction;
import dev.tsjava.api.ui.MenuRef;
import dev.tsjava.api.ui.Panel;
import dev.tsjava.api.ui.UiAction;

/** Handles that do nothing (UI not available). */
public final class NoOp {

    private NoOp() {}

    public static final UiAction ACTION = new UiAction() {
        @Override
        public UiAction setText(String text) {
            return this;
        }

        @Override
        public UiAction setToolTip(String toolTip) {
            return this;
        }

        @Override
        public UiAction setEnabled(boolean enabled) {
            return this;
        }

        @Override
        public UiAction setVisible(boolean visible) {
            return this;
        }

        @Override
        public UiAction setChecked(boolean checked) {
            return this;
        }

        @Override
        public UiAction setShortcut(String shortcut) {
            return this;
        }

        @Override
        public void remove() {}
    };

    public static final MenuRef MENU = new MenuRef() {
        @Override
        public UiAction addAction(String text, Runnable onClick) {
            return ACTION;
        }

        @Override
        public UiAction insertAction(String beforeText, String text, Runnable onClick) {
            return ACTION;
        }

        @Override
        public void addSeparator() {}

        @Override
        public MenuRef addSubMenu(String title) {
            return this;
        }

        @Override
        public void onAboutToShow(Runnable action) {}
    };

    public static final ClientAction CLIENT_ACTION = new ClientAction() {
        @Override
        public void trigger() {}

        @Override
        public Subscription onTriggered(Runnable listener) {
            return () -> {};
        }
    };

    public static final Panel PANEL = new Panel() {
        @Override
        public Panel setTitle(String title) {
            return this;
        }

        @Override
        public Panel setVisible(boolean visible) {
            return this;
        }

        @Override
        public Panel show() {
            return this;
        }

        @Override
        public Panel onClosed(Runnable action) {
            return this;
        }

        @Override
        public void remove() {}
    };
}
