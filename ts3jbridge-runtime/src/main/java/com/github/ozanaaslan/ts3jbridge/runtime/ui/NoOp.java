package com.github.ozanaaslan.ts3jbridge.runtime.ui;

import com.github.ozanaaslan.ts3jbridge.api.event.Subscription;
import com.github.ozanaaslan.ts3jbridge.api.ui.Bubble;
import com.github.ozanaaslan.ts3jbridge.api.ui.ClientAction;
import com.github.ozanaaslan.ts3jbridge.api.ui.ClassInfo;
import com.github.ozanaaslan.ts3jbridge.api.ui.ClientObject;
import com.github.ozanaaslan.ts3jbridge.api.ui.ClientObjects;
import com.github.ozanaaslan.ts3jbridge.api.ui.ObjectNode;
import com.github.ozanaaslan.ts3jbridge.api.ui.SignalHandler;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;
import com.github.ozanaaslan.ts3jbridge.api.ui.MenuRef;
import com.github.ozanaaslan.ts3jbridge.api.ui.Panel;
import com.github.ozanaaslan.ts3jbridge.api.ui.UiAction;

/** Handles that do nothing (UI not available). */
public final class NoOp {

    private NoOp() {}

    static final com.github.ozanaaslan.ts3jbridge.api.ui.ChatArea CHAT = new com.github.ozanaaslan.ts3jbridge.api.ui.ChatArea() {
        @Override
        public com.github.ozanaaslan.ts3jbridge.api.ui.WebPanel cover(java.nio.file.Path page) {
            throw new UnsupportedOperationException("The browser of TeamSpeak is not available here");
        }

        @Override
        public Subscription onTab(java.util.function.Consumer<Tab> handler) {
            return () -> {};
        }

        @Override
        public Subscription onSend(java.util.function.Predicate<String> handler) {
            return () -> {};
        }

        @Override
        public Subscription onFiles(java.util.function.Predicate<List<java.nio.file.Path>> handler) {
            return () -> {};
        }

        @Override
        public void insert(String text) {}

        @Override
        public void openPrivate(long server, int clientId, String uniqueId, String name, boolean front) {}

        @Override
        public com.github.ozanaaslan.ts3jbridge.api.ui.UiAction button(String text, String toolTip, Runnable onClick) {
            return ACTION;
        }
    };

    /** No client objects: lookups find nothing, handles complete exceptionally. */
    public static final ClientObjects OBJECTS = new ClientObjects() {
        private <T> CompletableFuture<T> unavailable() {
            return CompletableFuture.failedFuture(new IllegalStateException("The TeamSpeak UI is not available"));
        }

        @Override
        public CompletableFuture<List<ClientObject>> ofClass(String className) {
            return CompletableFuture.completedFuture(List.of());
        }

        @Override
        public CompletableFuture<List<ClientObject>> named(String objectName) {
            return CompletableFuture.completedFuture(List.of());
        }

        @Override
        public CompletableFuture<ClientObject> application() {
            return unavailable();
        }

        @Override
        public CompletableFuture<ClientObject> mainWindow() {
            return unavailable();
        }

        @Override
        public CompletableFuture<ObjectNode> tree() {
            return unavailable();
        }

        @Override
        public Subscription onSignal(String className, String signal, SignalHandler handler) {
            return () -> {};
        }

        @Override
        public Subscription onObject(String className, java.util.function.Consumer<ClientObject> handler) {
            return () -> {};
        }

        @Override
        public Subscription intercept(String className, String eventType, com.github.ozanaaslan.ts3jbridge.api.ui.EventInterceptor handler) {
            return () -> {};
        }

        @Override
        public Subscription change(String className, String property, Object value) {
            return () -> {};
        }

        @Override
        public CompletableFuture<Optional<ClassInfo>> describeClass(String className) {
            return CompletableFuture.completedFuture(Optional.empty());
        }
    };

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
        public UiAction addCheck(String text, boolean checked, java.util.function.Consumer<Boolean> onChange) {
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

    public static final com.github.ozanaaslan.ts3jbridge.api.ui.Badge BADGE = new com.github.ozanaaslan.ts3jbridge.api.ui.Badge() {
        @Override
        public com.github.ozanaaslan.ts3jbridge.api.ui.Badge show(java.awt.image.BufferedImage picture) {
            return this;
        }

        @Override
        public void remove() {}
    };

    public static final com.github.ozanaaslan.ts3jbridge.api.ui.ServerPage SERVER_PAGE = new com.github.ozanaaslan.ts3jbridge.api.ui.ServerPage() {
        @Override
        public com.github.ozanaaslan.ts3jbridge.api.ui.ServerPage setBanner(java.nio.file.Path picture, String link) {
            return this;
        }

        @Override
        public com.github.ozanaaslan.ts3jbridge.api.ui.ServerPage show() {
            return this;
        }

        @Override
        public com.github.ozanaaslan.ts3jbridge.api.ui.ServerPage setTitle(String title) {
            return this;
        }

        @Override
        public com.github.ozanaaslan.ts3jbridge.api.ui.ServerPage setRows(java.util.List<Row> rows) {
            return this;
        }

        @Override
        public com.github.ozanaaslan.ts3jbridge.api.ui.ServerPage event(Tone tone, String text) {
            return this;
        }

        @Override
        public com.github.ozanaaslan.ts3jbridge.api.ui.ServerPage earlier(String chat, java.util.List<Earlier> messages) {
            return this;
        }

        @Override
        public com.github.ozanaaslan.ts3jbridge.api.ui.ServerPage onTop(java.util.function.Consumer<String> handler) {
            return this;
        }

        @Override
        public com.github.ozanaaslan.ts3jbridge.api.ui.ServerPage clear(String chat) {
            return this;
        }

        @Override
        public com.github.ozanaaslan.ts3jbridge.api.ui.ServerPage message(String chat, String name, boolean own, String text) {
            return this;
        }

        @Override
        public com.github.ozanaaslan.ts3jbridge.api.ui.ServerPage openChat(String chat, Icon icon, String title, boolean front) {
            return this;
        }

        @Override
        public com.github.ozanaaslan.ts3jbridge.api.ui.ServerPage closeChat(String chat) {
            return this;
        }

        @Override
        public com.github.ozanaaslan.ts3jbridge.api.ui.ServerPage onChat(java.util.function.Consumer<String> handler) {
            return this;
        }

        @Override
        public com.github.ozanaaslan.ts3jbridge.api.ui.ServerPage picture(String chat, java.nio.file.Path picture, String link) {
            return this;
        }

        @Override
        public com.github.ozanaaslan.ts3jbridge.api.ui.ServerPage onLink(java.util.function.Predicate<String> handler) {
            return this;
        }

        @Override
        public com.github.ozanaaslan.ts3jbridge.api.ui.ServerPage onFiles(java.util.function.BiConsumer<String, java.util.List<java.nio.file.Path>> handler) {
            return this;
        }

        @Override
        public UiAction button(String text, String toolTip, Runnable onClick) {
            return ACTION;
        }

        @Override
        public com.github.ozanaaslan.ts3jbridge.api.ui.WebPanel cover(java.nio.file.Path page) {
            throw new UnsupportedOperationException("There is no browser");
        }

        @Override
        public com.github.ozanaaslan.ts3jbridge.api.ui.ServerPage onSend(java.util.function.BiConsumer<String, String> handler) {
            return this;
        }

        @Override
        public com.github.ozanaaslan.ts3jbridge.api.ui.ServerPage onMenu(java.util.function.Function<String, java.util.List<Item>> entries) {
            return this;
        }

        @Override
        public com.github.ozanaaslan.ts3jbridge.api.ui.ServerPage onActivate(java.util.function.Consumer<String> handler) {
            return this;
        }

        @Override
        public com.github.ozanaaslan.ts3jbridge.api.ui.ServerPage onDrag(java.util.function.BiConsumer<String, String> handler) {
            return this;
        }

        @Override
        public com.github.ozanaaslan.ts3jbridge.api.ui.ServerPage onMuteButton(java.util.function.Consumer<Boolean> speakers) {
            return this;
        }

        @Override
        public com.github.ozanaaslan.ts3jbridge.api.ui.ServerPage setMuted(boolean microphone, boolean speakers) {
            return this;
        }

        @Override
        public com.github.ozanaaslan.ts3jbridge.api.ui.ServerPage onClose(Runnable handler) {
            return this;
        }

        @Override
        public void remove() {}
    };

    public static final Bubble BUBBLE = new Bubble() {
        @Override
        public Bubble setText(String text) {
            return this;
        }

        @Override
        public void remove() {}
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
        public Panel reload() {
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
