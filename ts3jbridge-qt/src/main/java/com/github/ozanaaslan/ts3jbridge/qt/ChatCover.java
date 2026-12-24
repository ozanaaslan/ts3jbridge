package com.github.ozanaaslan.ts3jbridge.qt;

import com.github.ozanaaslan.ts3jbridge.api.event.Subscription;
import com.github.ozanaaslan.ts3jbridge.api.ui.ChatArea;
import com.github.ozanaaslan.ts3jbridge.api.ui.Panel;
import com.github.ozanaaslan.ts3jbridge.api.ui.UiAction;
import com.github.ozanaaslan.ts3jbridge.api.ui.WebPanel;
import io.qt.core.QDir;
import io.qt.core.QEvent;
import io.qt.core.QMetaMethod;
import io.qt.core.QMimeData;
import io.qt.core.QObject;
import io.qt.core.QPoint;
import io.qt.core.QUrl;
import io.qt.core.Qt;
import io.qt.gui.QColor;
import io.qt.gui.QImage;
import io.qt.gui.QKeyEvent;
import io.qt.gui.QKeySequence;
import io.qt.gui.QPalette;
import io.qt.widgets.QApplication;
import io.qt.widgets.QStackedWidget;
import io.qt.widgets.QTabWidget;
import io.qt.widgets.QTextEdit;
import io.qt.widgets.QToolButton;
import io.qt.widgets.QWidget;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.function.Consumer;
import java.util.function.Predicate;

/** {@link ChatArea} for one module. The page is a child of the tab widget, exactly over its pages. */
final class ChatCover implements ChatArea, QtUiProvider.Element {

    private static final int LOOK_EVERY = 400; // tabs get another channel or their properties without a signal

    private final QtUiProvider provider;
    private final QtUiProvider.Owner owner;
    private final ExecutorService messages;
    private final List<Consumer<Tab>> tabHandlers = new CopyOnWriteArrayList<>();
    private final List<Predicate<String>> sendHandlers = new CopyOnWriteArrayList<>();
    private final List<Predicate<List<Path>>> fileHandlers = new CopyOnWriteArrayList<>();
    private volatile Tab front;

    // UI thread
    private QTabWidget tabs;
    private QStackedWidget pages;
    private QTextEdit input;
    private Watcher watcher;
    private Page page;
    private QToolButton button;
    private boolean disposed;
    private final List<QWidget> marked = new ArrayList<>();

    ChatCover(QtUiProvider provider, QtUiProvider.Owner owner) {
        this.provider = provider;
        this.owner = owner;
        this.messages = Executors.newSingleThreadExecutor(r -> {
            Thread t = new Thread(r, "ts3jbridge-chat-" + owner.id);
            t.setDaemon(true);
            return t;
        });
        provider.submit(owner, main -> start(main));
    }

    private void start(QWidget main) {
        tabs = main.findChild(QTabWidget.class, "ChatTabWidget");
        input = main.findChild(QTextEdit.class, "ChatLineEdit");
        if (tabs == null || input == null) {
            throw new IllegalStateException("The chat was not found in this client");
        }
        pages = tabs.findChild(QStackedWidget.class, "qt_tabwidget_stackedwidget");
        watcher = new Watcher();
        pages.installEventFilter(watcher);
        input.installEventFilter(watcher);
        owner.elements.add(this);
        look();
    }

    private void onUi(Runnable action) {
        provider.submit(owner, main -> {
            if (!disposed && QtUiProvider.alive(tabs) && QtUiProvider.alive(input)) {
                action.run();
            }
        });
    }

    private void later(Runnable what) {
        if (!disposed) {
            messages.execute(() -> QtUiProvider.call(owner, what));
        }
    }

    // ---- tabs

    private void look() {
        if (disposed || owner.removed || !QtUiProvider.alive(tabs)) {
            return;
        }
        QWidget current = tabs.currentWidget();
        if (marked.remove(current)) {
            tabs.tabBar().setTabTextColor(tabs.currentIndex(), new QColor()); // the usual one
        }
        Tab now = tab(current);
        if (now != null && !now.equals(front)) {
            front = now;
            tabHandlers.forEach(h -> later(() -> h.accept(now)));
        }
        if (page != null && page.view.isVisible()) {
            page.view.raise(); // a tab that is new comes in front
        }
        QtThread.later(LOOK_EVERY, tabs, this::look);
    }

    private static Tab tab(QWidget w) {
        if (w == null || !(w.property("scHandlerID") instanceof Number server) || !(w.property("mode") instanceof Number mode)) {
            return null; // a tab of another module
        }
        return switch (mode.intValue()) {
            case 1 -> new Tab(server.longValue(), Kind.PRIVATE, String.valueOf(w.property("uniqueID")));
            case 2 -> new Tab(server.longValue(), Kind.CHANNEL, "");
            case 3 -> new Tab(server.longValue(), Kind.SERVER, "");
            default -> null;
        };
    }

    @Override
    public Subscription onTab(Consumer<Tab> handler) {
        tabHandlers.add(handler);
        Tab now = front;
        if (now != null) {
            later(() -> handler.accept(now));
        }
        return () -> tabHandlers.remove(handler);
    }

    @Override
    public void openPrivate(long server, int clientId, String uniqueId, String name, boolean inFront) {
        provider.submit(owner, main -> {
            if (disposed || !QtUiProvider.alive(tabs) || !QtUiProvider.alive(input)) {
                return;
            }
            Tab wanted = new Tab(server, Kind.PRIVATE, uniqueId);
            for (int i = 0; i < tabs.count(); i++) {
                if (wanted.equals(tab(tabs.widget(i)))) {
                    if (inFront) {
                        tabs.setCurrentIndex(i);
                    } else {
                        news(main, i);
                    }
                    return;
                }
            }
            QWidget before = tabs.currentWidget();
            boolean writing = input.hasFocus();
            for (QWidget view : Sections.serverViews(main)) {
                if (Sections.connection(view) == server) {
                    QMetaMethod open = MetaInfo.find(view.metaObject(), "onOpenChatRequest(anyID,QString,QString)", 3, QMetaMethod.MethodType.Slot);
                    if (open == null) {
                        throw new IllegalStateException("This client cannot open a chat");
                    }
                    open.invoke(view, Values.toQt(open, new Object[] {clientId, name, uniqueId}));
                    break;
                }
            }
            if (!inFront && QtUiProvider.alive(before)) {
                QWidget opened = tabs.currentWidget();
                tabs.setCurrentWidget(before);
                if (writing) {
                    input.setFocus();
                }
                news(main, opened == before ? tabs.count() - 1 : tabs.indexOf(opened));
            }
        });
    }

    /** Like after a message: another colour until the user looks, and the taskbar blinks if TeamSpeak is not in front. */
    private void news(QWidget main, int tab) {
        QApplication.alert(main);
        if (tab >= 0 && tab != tabs.currentIndex()) {
            tabs.tabBar().setTabTextColor(tab, tabs.palette().color(QPalette.ColorRole.Highlight));
            marked.add(tabs.widget(tab));
        }
    }

    // ---- the field

    @Override
    public Subscription onSend(Predicate<String> handler) {
        sendHandlers.add(handler);
        return () -> sendHandlers.remove(handler);
    }

    @Override
    public Subscription onFiles(Predicate<List<Path>> handler) {
        fileHandlers.add(handler);
        return () -> fileHandlers.remove(handler);
    }

    @Override
    public void insert(String text) {
        onUi(() -> {
            if (Boolean.TRUE.equals(input.property("helpTextVisible"))) {
                input.setFocus(); // the client takes its hint away then
            }
            input.setFocus();
            input.insertPlainText(text);
        });
    }

    private <T> boolean anyTakes(List<Predicate<T>> handlers, T what) {
        for (Predicate<T> h : handlers) {
            try {
                if (h.test(what)) {
                    return true;
                }
            } catch (RuntimeException e) {
                owner.logger.error("The chat handler failed", e);
            }
        }
        return false;
    }

    private boolean key(QKeyEvent key) {
        int code = key.key();
        boolean shift = key.modifiers().testFlag(Qt.KeyboardModifier.ShiftModifier);
        if ((code == Qt.Key.Key_Return.value() || code == Qt.Key.Key_Enter.value()) && !shift) {
            if (Boolean.TRUE.equals(input.property("helpTextVisible"))) {
                return false;
            }
            String text = input.toPlainText();
            if (text.isBlank() || text.startsWith("/") || !anyTakes(sendHandlers, text)) {
                return false;
            }
            input.clear();
            return true;
        }
        if (key.matches(QKeySequence.StandardKey.Paste) && !fileHandlers.isEmpty()) {
            List<Path> files = files(QApplication.clipboard().mimeData());
            return !files.isEmpty() && anyTakes(fileHandlers, files);
        }
        return false;
    }

    private List<Path> files(QMimeData data) {
        List<Path> files = new ArrayList<>();
        if (data == null) {
            return files;
        }
        for (QUrl url : data.urls()) {
            if (url.isLocalFile()) {
                files.add(Path.of(QDir.toNativeSeparators(url.toLocalFile())));
            }
        }
        if (files.isEmpty() && data.hasImage() && !data.hasText() && data.imageData() instanceof QImage picture && !picture.isNull()) {
            try {
                Path file = Files.createTempFile("picture-", ".png");
                if (picture.save(file.toString(), "PNG")) {
                    files.add(file);
                }
            } catch (java.io.IOException e) {
                owner.logger.warn("Cannot take the picture from the clipboard: {}", e.toString());
            }
        }
        return files;
    }

    private final class Watcher extends QObject {
        @Override
        public boolean eventFilter(QObject watched, QEvent event) {
            if (disposed || owner.removed || event == null) {
                return false;
            }
            try {
                if (event instanceof QKeyEvent key && event.type() == QEvent.Type.KeyPress && watched == input) {
                    return key(key);
                }
                if (watched == pages && page != null && (event.type() == QEvent.Type.Resize || event.type() == QEvent.Type.Move || event.type() == QEvent.Type.Show)) {
                    page.fit();
                }
            } catch (RuntimeException e) {
                owner.logger.error("The chat failed", e);
            }
            return false;
        }
    }

    // ---- the button

    @Override
    public UiAction button(String text, String toolTip, Runnable onClick) {
        onUi(() -> {
            if (button != null || tabs.cornerWidget(Qt.Corner.BottomRightCorner) != null) {
                return;
            }
            button = new QToolButton(tabs);
            button.setAutoRaise(true);
            button.setFocusPolicy(Qt.FocusPolicy.NoFocus);
            button.clicked.connect(Slots.<Boolean>accept(on -> later(onClick)));
            tabs.setCornerWidget(button, Qt.Corner.BottomRightCorner);
            write(text);
            button.setToolTip(toolTip);
        });
        return new UiAction() {
            @Override
            public UiAction setText(String value) {
                onUi(() -> write(value));
                return this;
            }

            @Override
            public UiAction setToolTip(String value) {
                onUi(() -> button.setToolTip(value));
                return this;
            }

            @Override
            public UiAction setChecked(boolean checked) {
                onUi(() -> {
                    button.setCheckable(true);
                    button.setChecked(checked);
                });
                return this;
            }

            @Override
            public UiAction setShortcut(String shortcut) {
                onUi(() -> button.setShortcut(shortcut));
                return this;
            }

            @Override
            public UiAction setEnabled(boolean enabled) {
                onUi(() -> button.setEnabled(enabled));
                return this;
            }

            @Override
            public UiAction setVisible(boolean visible) {
                onUi(() -> button.setVisible(visible));
                return this;
            }

            @Override
            public void remove() {
                onUi(ChatCover.this::noButton);
            }
        };
    }

    private void write(String text) {
        if (button != null) {
            button.setText(text);
            button.setVisible(!text.isEmpty());
        }
    }

    private void noButton() {
        if (QtUiProvider.alive(button)) {
            tabs.setCornerWidget(null, Qt.Corner.BottomRightCorner);
            button.dispose();
        }
        button = null;
    }

    // ---- the page

    @Override
    public WebPanel cover(Path file) {
        Page p = new Page();
        onUi(() -> {
            if (page != null) {
                page.end();
            }
            page = p;
            p.view = new WebView(tabs, file, text -> later(() -> p.handler.accept(text)), owner.logger);
            p.view.hide();
            p.view.takeFiles(data -> {
                List<Path> files = files(data);
                return !files.isEmpty() && anyTakes(fileHandlers, files);
            });
            p.fit();
        });
        return p;
    }

    private final class Page implements WebPanel {
        private WebView view;
        private volatile Consumer<String> handler = t -> {};

        private void on(Runnable action) {
            onUi(() -> {
                if (page == this && QtUiProvider.alive(view)) {
                    action.run();
                }
            });
        }

        void fit() {
            if (QtUiProvider.alive(view)) {
                view.setGeometry(pages.geometry());
            }
        }

        void end() {
            if (QtUiProvider.alive(view)) {
                view.hide();
                view.end();
            }
            view = null;
        }

        @Override
        public WebPanel send(String text) {
            on(() -> view.post(text));
            return this;
        }

        @Override
        public WebPanel onMessage(Consumer<String> value) {
            handler = value;
            return this;
        }

        @Override
        public Panel setTitle(String title) {
            return this; // it has none
        }

        @Override
        public Panel setVisible(boolean visible) {
            on(() -> {
                view.setVisible(visible);
                if (visible) {
                    fit();
                    view.raise();
                }
            });
            return this;
        }

        @Override
        public Panel show() {
            return setVisible(true);
        }

        @Override
        public Panel reload() {
            on(() -> view.again());
            return this;
        }

        @Override
        public Panel onClosed(Runnable action) {
            return this; // the user cannot close it
        }

        @Override
        public void remove() {
            on(() -> {
                end();
                page = null;
            });
        }
    }

    @Override
    public void dispose(boolean shuttingDown) {
        if (disposed) {
            return;
        }
        disposed = true;
        messages.shutdown();
        if (QtUiProvider.alive(pages)) {
            pages.removeEventFilter(watcher);
        }
        if (QtUiProvider.alive(input)) {
            input.removeEventFilter(watcher);
        }
        if (page != null) {
            page.end();
            page = null;
        }
        if (QtUiProvider.alive(tabs)) {
            noButton();
        }
        watcher.disposeLater();
    }
}
