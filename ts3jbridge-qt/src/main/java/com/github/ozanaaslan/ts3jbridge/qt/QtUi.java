package com.github.ozanaaslan.ts3jbridge.qt;

import com.github.ozanaaslan.ts3jbridge.runtime.ui.SwingUiProvider;
import com.github.ozanaaslan.ts3jbridge.api.event.Subscription;
import com.github.ozanaaslan.ts3jbridge.api.ui.ClientAction;
import com.github.ozanaaslan.ts3jbridge.api.ui.DockArea;
import com.github.ozanaaslan.ts3jbridge.api.ui.MenuRef;
import com.github.ozanaaslan.ts3jbridge.api.ui.Panel;
import com.github.ozanaaslan.ts3jbridge.api.ui.Placement;
import com.github.ozanaaslan.ts3jbridge.api.ui.QtCallback;
import com.github.ozanaaslan.ts3jbridge.api.ui.Section;
import com.github.ozanaaslan.ts3jbridge.api.ui.Ui;
import com.github.ozanaaslan.ts3jbridge.api.ui.UiAction;
import com.github.ozanaaslan.ts3jbridge.qt.QtUiProvider.Element;
import com.github.ozanaaslan.ts3jbridge.qt.QtUiProvider.Owner;
import io.qt.core.QEvent;
import io.qt.core.QMetaObject;
import io.qt.core.QObject;
import io.qt.core.QPoint;
import io.qt.core.QTimer;
import io.qt.core.Qt;
import io.qt.gui.QCloseEvent;
import io.qt.gui.QKeySequence;
import io.qt.widgets.QAction;
import io.qt.widgets.QDockWidget;
import io.qt.widgets.QMainWindow;
import io.qt.widgets.QMenu;
import io.qt.widgets.QMenuBar;
import io.qt.widgets.QTabWidget;
import io.qt.widgets.QVBoxLayout;
import io.qt.widgets.QWidget;
import java.awt.EventQueue;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Function;
import java.util.function.Supplier;
import javax.swing.JComponent;

/** {@link Ui} for one owner. Every call becomes an operation on TeamSpeak's UI thread. */
final class QtUi implements Ui {

    private static final AtomicInteger SERIAL = new AtomicInteger();

    private final QtUiProvider provider;
    private final Owner owner;
    private volatile QtObjects objects;

    QtUi(QtUiProvider provider, Owner owner) {
        this.provider = provider;
        this.owner = owner;
    }

    private void op(QtUiProvider.Op op) {
        provider.submit(owner, op);
    }

    private void add(Element e) {
        if (owner.removed) {
            e.dispose(false);
        } else {
            owner.elements.add(e);
        }
    }

    private void forget(Element e) {
        owner.elements.remove(e);
    }

    // ---- Ui ----------------------------------------------------------------

    @Override
    public boolean isAvailable() {
        return provider.isAvailable();
    }

    @Override
    public MenuRef menu(String... path) {
        List<String> p = List.of(path);
        return new QtMenu(String.join(" > ", p), main -> QtUiProvider.findMenu(main, p));
    }

    @Override
    public MenuRef addMenu(String title) {
        QMenu[] holder = new QMenu[1];
        op(main -> {
            QMenuBar bar = main.menuBar();
            QMenu menu = new QMenu(title, bar);
            QAction help = null;
            List<QAction> top = bar.actions();
            if (!top.isEmpty() && QtUiProvider.plain(top.get(top.size() - 1).text()).equalsIgnoreCase("Help")) {
                help = top.get(top.size() - 1);
            }
            QAction menuAction = help != null ? bar.insertMenu(help, menu) : bar.addMenu(menu);
            holder[0] = menu;
            add(shuttingDown -> {
                if (QtUiProvider.alive(bar) && QtUiProvider.alive(menuAction)) {
                    bar.removeAction(menuAction);
                }
                if (QtUiProvider.alive(menu)) {
                    menu.dispose();
                }
            });
        });
        return new QtMenu(title, main -> holder[0]);
    }

    @Override
    public UiAction addToolBarButton(String text, String toolTip, Runnable onClick) {
        QtAction action = new QtAction(text, onClick);
        action.toolTip = toolTip;
        op(main -> action.attach(Sections.toolBar(main), null, "toolbar"));
        return action;
    }

    @Override
    public MenuRef microphoneMenu() {
        op(main -> {
            ButtonMenu menu = provider.microphoneMenu(main);
            menu.use();
            add(shuttingDown -> provider.releaseButtonMenu(menu));
        });
        return new QtMenu("microphone button", main -> provider.microphoneMenu(main).menu());
    }

    @Override
    public MenuRef speakerMenu() {
        op(main -> {
            ButtonMenu menu = provider.speakerMenu(main);
            menu.use();
            add(shuttingDown -> provider.releaseButtonMenu(menu));
        });
        return new QtMenu("speaker button", main -> provider.speakerMenu(main).menu());
    }

    @Override
    public com.github.ozanaaslan.ts3jbridge.api.ui.Bubble bubble(com.github.ozanaaslan.ts3jbridge.api.client.Client client) {
        return new QtBubble(client);
    }

    @Override
    public com.github.ozanaaslan.ts3jbridge.api.ui.Badge badge(com.github.ozanaaslan.ts3jbridge.api.client.Client client) {
        return new QtBadge(client);
    }

    private final class QtBadge implements com.github.ozanaaslan.ts3jbridge.api.ui.Badge, Element {
        private final com.github.ozanaaslan.ts3jbridge.api.client.Client client;
        private Bubbles.Entry entry; // UI thread
        private boolean removed; // UI thread

        QtBadge(com.github.ozanaaslan.ts3jbridge.api.client.Client client) {
            this.client = client;
        }

        @Override
        public com.github.ozanaaslan.ts3jbridge.api.ui.Badge show(java.awt.image.BufferedImage picture) {
            op(main -> {
                if (removed || entry == null && picture == null) {
                    return;
                }
                if (entry == null) {
                    entry = provider.bubbles(main).addBadge(client);
                    add(this);
                }
                entry.setPicture(picture);
            });
            return this;
        }

        @Override
        public void remove() {
            op(main -> {
                forget(this);
                dispose(false);
            });
        }

        @Override
        public void dispose(boolean shuttingDown) {
            removed = true;
            if (entry != null) {
                entry.remove();
                entry = null;
            }
        }
    }

    private final class QtBubble implements com.github.ozanaaslan.ts3jbridge.api.ui.Bubble, Element {
        private final com.github.ozanaaslan.ts3jbridge.api.client.Client client;
        private Bubbles.Entry entry; // UI thread
        private boolean removed; // UI thread

        QtBubble(com.github.ozanaaslan.ts3jbridge.api.client.Client client) {
            this.client = client;
        }

        @Override
        public com.github.ozanaaslan.ts3jbridge.api.ui.Bubble setText(String text) {
            op(main -> {
                if (removed) {
                    return;
                }
                if (entry == null) {
                    entry = provider.bubbles(main).add(client);
                    add(this);
                }
                entry.setText(text == null ? "" : text);
            });
            return this;
        }

        @Override
        public void remove() {
            op(main -> {
                forget(this);
                dispose(false);
            });
        }

        @Override
        public void dispose(boolean shuttingDown) {
            removed = true;
            if (entry != null) {
                entry.remove();
                entry = null;
            }
        }
    }

    @Override
    public Panel dock(String title, DockArea area, Supplier<? extends JComponent> content) {
        QtPanel panel = new QtPanel(title, content, 360, 480);
        op(new QtUiProvider.Op() {
            @Override
            public void apply(QMainWindow main) {
                if (!SwingHost.Embedding.supported()) {
                    fallback();
                    return;
                }
                panel.createDock(main, area);
            }

            @Override
            public void fallback() {
                panel.useFallback();
            }
        });
        return panel;
    }

    static Qt.DockWidgetArea area(DockArea area) {
        return switch (area) {
            case LEFT -> Qt.DockWidgetArea.LeftDockWidgetArea;
            case RIGHT -> Qt.DockWidgetArea.RightDockWidgetArea;
            case TOP -> Qt.DockWidgetArea.TopDockWidgetArea;
            case BOTTOM -> Qt.DockWidgetArea.BottomDockWidgetArea;
        };
    }

    @Override
    public com.github.ozanaaslan.ts3jbridge.api.ui.ChatArea chat() {
        return new ChatCover(provider, owner);
    }

    @Override
    public com.github.ozanaaslan.ts3jbridge.api.ui.ServerPage serverPage(String title) {
        return new QtServerPage(provider, owner, title);
    }

    @Override
    public Subscription onConnect(String scheme, java.util.function.Consumer<com.github.ozanaaslan.ts3jbridge.api.ui.ConnectRequest> handler) {
        return ConnectDialogs.watch(provider, owner, scheme, handler);
    }

    @Override
    public Subscription onLink(String scheme, java.util.function.Consumer<com.github.ozanaaslan.ts3jbridge.api.ui.LinkClick> handler) {
        return ChatLinks.watch(provider, owner, scheme, handler);
    }

    @Override
    public void browse(String address) {
        String url = SwingUiProvider.webAddress(address);
        op(main -> {
            if (!io.qt.gui.QDesktopServices.openUrl(new io.qt.core.QUrl(url))) { // in a Flatpak through its portal
                owner.logger.warn("No browser could be opened");
            }
        });
    }

    @Override
    public boolean hasBrowser() {
        return provider.isAvailable() && provider.hasBrowser();
    }

    @Override
    public com.github.ozanaaslan.ts3jbridge.api.ui.WebPanel webDock(String title, DockArea area, java.nio.file.Path page) {
        if (!hasBrowser()) {
            throw new UnsupportedOperationException("The browser of TeamSpeak is not available here");
        }
        WebDock dock = new WebDock(provider, owner, title, page);
        op(main -> dock.create(main, area));
        return dock;
    }

    @Override
    public Panel window(String title, int width, int height, Supplier<? extends JComponent> content) {
        QtPanel panel = new QtPanel(title, content, width, height);
        op(new QtUiProvider.Op() {
            @Override
            public void apply(QMainWindow main) {
                if (!SwingHost.Embedding.supported()) {
                    fallback();
                    return;
                }
                panel.createWindow(main);
            }

            @Override
            public void fallback() {
                panel.useFallback();
            }
        });
        return panel;
    }

    @Override
    public Panel embed(Section section, Placement placement, Supplier<? extends JComponent> content) {
        QtPanel panel = new QtPanel(section.name(), content, 300, 200);
        op(new QtUiProvider.Op() {
            @Override
            public void apply(QMainWindow main) {
                if (!SwingHost.Embedding.supported()) {
                    fallback();
                    return;
                }
                panel.createEmbedded(main, section, placement);
            }

            @Override
            public void fallback() {
                // Inline content makes no sense as a separate window.
                provider.fallback.warnUnavailable(owner.id, owner.logger, "Placing panels inside the TeamSpeak window");
            }
        });
        return panel;
    }

    @Override
    public ClientAction clientAction(String... menuPath) {
        List<String> path = List.of(menuPath);
        return new ClientAction() {
            @Override
            public void trigger() {
                op(main -> resolve(main).trigger());
            }

            @Override
            public Subscription onTriggered(Runnable listener) {
                Element[] element = new Element[1];
                boolean[] cancelled = new boolean[1];
                op(main -> {
                    if (cancelled[0]) {
                        return;
                    }
                    QAction action = resolve(main);
                    QMetaObject.Connection c = action.triggered.connect(Slots.run(() -> QtUiProvider.call(owner, listener)));
                    element[0] = shuttingDown -> QObject.disconnect(c);
                    add(element[0]);
                });
                return () -> op(main -> {
                    cancelled[0] = true;
                    if (element[0] != null) {
                        forget(element[0]);
                        element[0].dispose(false);
                    }
                });
            }

            private QAction resolve(QMainWindow main) {
                QAction a = QtUiProvider.findAction(main, path);
                if (a == null) {
                    throw new IllegalStateException("No client menu entry " + String.join(" > ", path));
                }
                return a;
            }
        };
    }

    @Override
    public com.github.ozanaaslan.ts3jbridge.api.ui.ClientObjects objects() {
        QtObjects o = objects;
        if (o == null) {
            synchronized (this) {
                if (objects == null) {
                    objects = new QtObjects(provider, owner);
                }
                o = objects;
            }
        }
        return o;
    }

    @Override
    public void withQt(QtCallback callback) {
        op(callback::run);
    }

    @Override
    public CompletableFuture<String> describe() {
        CompletableFuture<String> result = new CompletableFuture<>();
        op(new QtUiProvider.Op() {
            @Override
            public void apply(QMainWindow main) {
                result.complete(QtUiProvider.outline(main));
            }

            @Override
            public void fallback() {
                result.complete("TeamSpeak UI not available: " + provider.describe());
            }
        });
        return result;
    }

    @Override
    public Subscription whenReady(Runnable action) {
        boolean[] cancelled = new boolean[1];
        op(main -> {
            if (!cancelled[0]) {
                QtUiProvider.call(owner, action);
            }
        });
        return () -> cancelled[0] = true;
    }

    // ---- menus and actions --------------------------------------------------

    private final class QtMenu implements MenuRef {
        private final String label;
        private final Function<QMainWindow, QMenu> resolver;

        QtMenu(String label, Function<QMainWindow, QMenu> resolver) {
            this.label = label;
            this.resolver = resolver;
        }

        private QMenu resolve(QMainWindow main) {
            QMenu m = resolver.apply(main);
            if (!QtUiProvider.alive(m)) {
                throw new IllegalStateException("No menu '" + label + "' in the menu bar");
            }
            return m;
        }

        @Override
        public UiAction addAction(String text, Runnable onClick) {
            QtAction action = new QtAction(text, onClick);
            op(main -> action.attach(resolve(main), null, label));
            return action;
        }

        @Override
        public UiAction addCheck(String text, boolean checked, java.util.function.Consumer<Boolean> onChange) {
            QtAction[] self = new QtAction[1];
            self[0] = new QtAction(text, () -> onChange.accept(self[0].checked));
            self[0].checked = checked;
            op(main -> self[0].attach(resolve(main), null, label));
            return self[0];
        }

        @Override
        public UiAction insertAction(String beforeText, String text, Runnable onClick) {
            QtAction action = new QtAction(text, onClick);
            op(main -> action.attach(resolve(main), beforeText, label));
            return action;
        }

        @Override
        public void addSeparator() {
            op(main -> {
                QMenu m = resolve(main);
                QAction sep = new QAction(m);
                sep.setSeparator(true);
                m.addAction(sep);
                add(shuttingDown -> {
                    if (QtUiProvider.alive(m) && QtUiProvider.alive(sep)) {
                        m.removeAction(sep);
                    }
                    if (QtUiProvider.alive(sep)) {
                        sep.dispose();
                    }
                });
            });
        }

        @Override
        public MenuRef addSubMenu(String title) {
            QMenu[] holder = new QMenu[1];
            op(main -> {
                QMenu parent = resolve(main);
                QMenu sub = new QMenu(title, main);
                QAction entry = sub.menuAction();
                parent.addAction(entry);
                holder[0] = sub;
                QMetaObject.Connection keep = parent.aboutToShow.connect(Slots.run(() -> {
                    if (!parent.actions().contains(entry)) {
                        parent.addAction(entry);
                    }
                }));
                add(shuttingDown -> {
                    QObject.disconnect(keep);
                    if (QtUiProvider.alive(parent) && QtUiProvider.alive(entry)) {
                        parent.removeAction(entry);
                    }
                    if (QtUiProvider.alive(sub)) {
                        sub.dispose();
                    }
                });
            });
            return new QtMenu(label + " > " + title, main -> holder[0]);
        }

        @Override
        public void onAboutToShow(Runnable action) {
            op(main -> {
                QMenu m = resolve(main);
                QMetaObject.Connection c = m.aboutToShow.connect(Slots.run(() -> QtUiProvider.call(owner, action)));
                add(shuttingDown -> QObject.disconnect(c));
            });
        }
    }

    /** A menu entry or toolbar button. Properties are cached and applied on the UI thread. */
    private final class QtAction implements UiAction, Element {
        private final Runnable onClick;
        private volatile String text;
        volatile String toolTip;
        private volatile boolean enabled = true;
        private volatile boolean visible = true;
        private volatile Boolean checked;
        private volatile String shortcut;

        // UI thread
        private QAction action;
        private QWidget container;
        private QMetaObject.Connection keepInMenu;
        private boolean removed;

        QtAction(String text, Runnable onClick) {
            this.text = text;
            this.onClick = onClick;
        }

        void attach(QWidget target, String beforeText, String where) {
            if (removed) {
                return;
            }
            container = target;
            action = new QAction(text, null);
            apply();
            action.triggered.connect(Slots.run(() -> {
                if (action.isCheckable()) {
                    checked = action.isChecked(); // Qt has already changed it
                }
                owner.logger.debug("Action triggered: {}", text);
                QtUiProvider.call(owner, onClick);
            }));
            owner.logger.debug("Added action '{}' to {}", text, where);
            insert(beforeText);
            if (target instanceof QMenu menu) {
                // Some client menus are rebuilt while running; put the entry back if it disappeared.
                keepInMenu = menu.aboutToShow.connect(Slots.run(() -> {
                    if (QtUiProvider.alive(action) && !menu.actions().contains(action)) {
                        insert(beforeText);
                    }
                }));
            } else if (target instanceof io.qt.widgets.QToolBar bar) {
                ToolBarKeeper.keep(bar, action);
            }
            add(this);
        }

        private void insert(String beforeText) {
            QAction before = null;
            if (beforeText != null) {
                for (QAction a : container.actions()) {
                    if (QtUiProvider.plain(a.text()).equalsIgnoreCase(QtUiProvider.plain(beforeText))) {
                        before = a;
                        break;
                    }
                }
            }
            if (before != null) {
                container.insertAction(before, action);
            } else {
                container.addAction(action);
            }
        }

        private void apply() {
            if (!QtUiProvider.alive(action)) {
                return;
            }
            action.setText(text);
            action.setToolTip(toolTip == null ? QtUiProvider.plain(text) : toolTip);
            action.setEnabled(enabled);
            action.setVisible(visible);
            if (checked != null) {
                action.setCheckable(true);
                action.setChecked(checked);
            }
            if (shortcut != null) {
                action.setShortcut(new QKeySequence(shortcut));
            }
        }

        private UiAction update() {
            op(main -> apply());
            return this;
        }

        @Override
        public UiAction setText(String value) {
            text = value;
            return update();
        }

        @Override
        public UiAction setToolTip(String value) {
            toolTip = value;
            return update();
        }

        @Override
        public UiAction setEnabled(boolean value) {
            enabled = value;
            return update();
        }

        @Override
        public UiAction setVisible(boolean value) {
            visible = value;
            return update();
        }

        @Override
        public UiAction setChecked(boolean value) {
            checked = value;
            return update();
        }

        @Override
        public UiAction setShortcut(String value) {
            shortcut = value;
            return update();
        }

        @Override
        public void remove() {
            op(main -> {
                forget(this);
                dispose(false);
            });
        }

        @Override
        public void dispose(boolean shuttingDown) {
            removed = true;
            if (keepInMenu != null) {
                QObject.disconnect(keepInMenu);
            }
            ToolBarKeeper.forget(action);
            if (QtUiProvider.alive(container) && QtUiProvider.alive(action)) {
                container.removeAction(action);
            }
            if (QtUiProvider.alive(action)) {
                action.dispose();
            }
        }
    }

    // ---- panels -------------------------------------------------------------

    /** Dock, window or embedded section(s) showing Swing content. */
    private final class QtPanel implements Panel, Element {
        private final Supplier<? extends JComponent> content;
        private final int width;
        private final int height;
        private final String hostName = "ts3jbridge:" + owner.id + ":" + SERIAL.incrementAndGet();
        private volatile String title;
        private volatile Runnable onClosed;
        private volatile Panel fallbackPanel;

        // UI thread
        private PanelDock dock;
        private QWidget window;
        private final List<SwingHost> hosts = new ArrayList<>();
        private final List<Runnable> undo = new ArrayList<>();
        private QTabWidget tabs;
        private boolean disposed;

        QtPanel(String title, Supplier<? extends JComponent> content, int width, int height) {
            this.title = title;
            this.content = content;
            this.width = width;
            this.height = height;
        }

        void useFallback() {
            if (fallbackPanel == null) {
                fallbackPanel = provider.fallback.frame(owner.id, title, width, height, content);
                if (onClosed != null) {
                    fallbackPanel.onClosed(onClosed);
                }
            }
        }

        private SwingHost newHost(QWidget parent) {
            SwingHost host = new SwingHost(parent, content, owner.logger, width, height);
            host.setObjectName(hostName);
            hosts.add(host);
            return host;
        }

        void createDock(QMainWindow main, DockArea area) {
            dock = new PanelDock(title, main, this::fireClosed);
            dock.setObjectName(hostName + ":dock");
            dock.setWidget(newHost(dock));
            main.addDockWidget(QtUi.area(area), dock);
            dock.show();
            add(this);
        }

        void createWindow(QMainWindow main) {
            window = new PanelWindow(main, this::fireClosed);
            window.setObjectName(hostName + ":window");
            window.setWindowTitle(title);
            QVBoxLayout layout = new QVBoxLayout(window);
            layout.setContentsMargins(0, 0, 0, 0);
            layout.addWidget(newHost(window));
            window.resize(width, height);
            QPoint center = main.geometry().center();
            window.move(Math.max(0, center.x() - width / 2), Math.max(0, center.y() - height / 2));
            window.show();
            window.raise();
            window.activateWindow();
            add(this);
        }

        void createEmbedded(QMainWindow main, Section section, Placement placement) {
            if (section.perServerTab()) {
                QTabWidget manager = Sections.serverViewManager(main);
                if (manager == null) {
                    throw new IllegalStateException("server tabs not found in the TeamSpeak window");
                }
                tabs = manager;
                Runnable refresh = () -> {
                    if (disposed) {
                        return;
                    }
                    for (QWidget view : Sections.serverViews(main)) {
                        if (view.findChild(QWidget.class, hostName) == null) {
                            try {
                                Sections.Placed placed = Sections.place(main, section, placement, view, title, this::newHost);
                                undo.add(placed.undo());
                                placed.host().show();
                            } catch (RuntimeException e) {
                                owner.logger.warn("Could not add panel to a server tab: {}", e.getMessage());
                            }
                        }
                    }
                };
                QMetaObject.Connection changed = manager.currentChanged.connect(Slots.<Integer>accept(i -> refresh.run()));
                QObject watcher = new QObject() {
                    @Override
                    public boolean eventFilter(QObject watched, QEvent event) {
                        if (event.type() == QEvent.Type.ChildAdded) {
                            QtThread.later(50, manager, refresh);
                        }
                        return false;
                    }
                };
                manager.installEventFilter(watcher);
                undo.add(() -> {
                    QObject.disconnect(changed);
                    if (QtUiProvider.alive(manager)) {
                        manager.removeEventFilter(watcher);
                    }
                    watcher.dispose();
                });
                refresh.run();
            } else {
                Sections.Placed placed = Sections.place(main, section, placement, null, title, this::newHost);
                undo.add(placed.undo());
                placed.host().show();
            }
            add(this);
        }

        private void fireClosed() {
            if (disposed) {
                return; // removed by the module or ts3jbridge, not closed by the user
            }
            owner.logger.debug("Panel closed by the user: {}", title);
            Runnable r = onClosed;
            if (r != null) {
                EventQueue.invokeLater(() -> QtUiProvider.call(owner, r));
            }
        }

        private void onUi(java.util.function.Consumer<QtPanel> action) {
            op(main -> {
                if (!disposed) {
                    action.accept(this);
                }
            });
        }

        @Override
        public Panel setTitle(String value) {
            title = value;
            if (fallbackPanel != null) {
                fallbackPanel.setTitle(value);
            }
            onUi(p -> {
                if (QtUiProvider.alive(dock)) {
                    dock.setWindowTitle(value);
                }
                if (QtUiProvider.alive(window)) {
                    window.setWindowTitle(value);
                }
                for (SwingHost h : hosts) {
                    QWidget parent = QtUiProvider.alive(h) ? h.parentWidget() : null;
                    if (parent != null && parent.parentWidget() instanceof QTabWidget tw && tw.indexOf(h) >= 0) {
                        tw.setTabText(tw.indexOf(h), value);
                    }
                }
            });
            return this;
        }

        @Override
        public Panel setVisible(boolean visible) {
            if (fallbackPanel != null) {
                fallbackPanel.setVisible(visible);
            }
            Panel before = fallbackPanel;
            onUi(p -> {
                if (fallbackPanel != before) { // it was only made meanwhile
                    fallbackPanel.setVisible(visible);
                } else if (QtUiProvider.alive(dock)) {
                    dock.setVisibleQuietly(visible);
                } else if (QtUiProvider.alive(window)) {
                    window.setVisible(visible);
                } else {
                    hosts.stream().filter(QtUiProvider::alive).forEach(h -> h.setVisible(visible));
                }
            });
            return this;
        }

        @Override
        public Panel show() {
            if (fallbackPanel != null) {
                fallbackPanel.show();
            }
            onUi(p -> {
                QWidget top = QtUiProvider.alive(dock) ? dock : QtUiProvider.alive(window) ? window : null;
                if (top != null) {
                    top.show();
                    top.raise();
                    top.activateWindow();
                }
                for (SwingHost h : hosts) {
                    if (QtUiProvider.alive(h) && h.parentWidget() != null && h.parentWidget().parentWidget() instanceof QTabWidget tw && tw.indexOf(h) >= 0) {
                        tw.setCurrentWidget(h);
                    }
                }
            });
            return this;
        }

        @Override
        public Panel reload() {
            if (fallbackPanel != null) {
                fallbackPanel.reload();
            }
            onUi(p -> hosts.stream().filter(QtUiProvider::alive).forEach(SwingHost::reload));
            return this;
        }

        @Override
        public Panel onClosed(Runnable action) {
            onClosed = action;
            if (fallbackPanel != null) {
                fallbackPanel.onClosed(action);
            }
            return this;
        }

        @Override
        public void remove() {
            if (fallbackPanel != null) {
                fallbackPanel.remove();
            }
            op(main -> {
                forget(this);
                dispose(false);
            });
        }

        @Override
        public void dispose(boolean shuttingDown) {
            if (disposed) {
                return;
            }
            disposed = true;
            for (Runnable r : undo) {
                try {
                    r.run();
                } catch (RuntimeException e) {
                    owner.logger.debug("UI cleanup step failed: {}", e.toString());
                }
            }
            List<SwingHost> live = hosts.stream().filter(QtUiProvider::alive).toList();
            QWidget container = QtUiProvider.alive(dock) ? dock : QtUiProvider.alive(window) ? window : null;
            if (container != null) {
                container.hide();
            }
            live.forEach(QWidget::hide);
            Runnable deleteQt = () -> {
                if (QtUiProvider.alive(dock)) {
                    QMainWindow main = (QMainWindow) dock.parentWidget();
                    if (QtUiProvider.alive(main)) {
                        main.removeDockWidget(dock);
                    }
                }
                live.stream().filter(QtUiProvider::alive).forEach(QObject::dispose);
                if (QtUiProvider.alive(container)) {
                    container.dispose();
                }
            };
            if (shuttingDown) {
                live.forEach(SwingHost::releaseNow);
                deleteQt.run();
            } else if (live.isEmpty()) {
                deleteQt.run();
            } else {
                // Swing first (its windows are children of ours), then the Qt widgets.
                AtomicInteger remaining = new AtomicInteger(live.size());
                for (SwingHost h : live) {
                    h.release(() -> {
                        if (remaining.decrementAndGet() == 0) {
                            deleteQt.run();
                        }
                    });
                }
            }
        }
    }
}
