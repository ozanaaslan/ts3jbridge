package com.github.ozanaaslan.ts3jbridge.qt;

import com.github.ozanaaslan.ts3jbridge.api.log.Logger;
import com.github.ozanaaslan.ts3jbridge.api.ui.Ui;
import com.github.ozanaaslan.ts3jbridge.runtime.ui.SwingUiProvider;
import com.github.ozanaaslan.ts3jbridge.runtime.ui.UiProvider;
import io.qt.core.QCoreApplication;
import io.qt.core.QLibrary;
import io.qt.core.QLibraryInfo;
import io.qt.core.QMetaObject;
import io.qt.core.QObject;
import io.qt.core.QTimer;
import io.qt.core.Qt;
import io.qt.widgets.QApplication;
import io.qt.widgets.QMainWindow;
import io.qt.widgets.QMenu;
import io.qt.widgets.QWidget;
import java.awt.EventQueue;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

/**
 * {@link UiProvider} on top of the TeamSpeak client's own Qt widgets.
 *
 * <p>All Qt objects are touched only on TeamSpeak's UI thread: public calls
 * enqueue {@link Op}s that run there once QtJambi is loaded and the main
 * window exists. Everything is recorded per owner so a module's additions can
 * be removed when it stops.
 */
public final class QtUiProvider implements UiProvider {

    /** A change to the client UI, applied on the UI thread. */
    interface Op {
        void apply(QMainWindow main) throws Exception;

        /** Called instead of {@link #apply} when the Qt layer failed. */
        default void fallback() {}
    }

    /** Something an owner added; removed on the UI thread. */
    interface Element {
        void dispose(boolean shuttingDown);
    }

    static final class Owner {
        final String id;
        final Logger logger;
        final List<Element> elements = new CopyOnWriteArrayList<>();
        volatile boolean removed;

        Owner(String id, Logger logger) {
            this.id = id;
            this.logger = logger;
        }
    }

    private enum State { LOADING, READY, FAILED }

    private final Logger logger;
    final SwingUiProvider fallback;
    private final ClassLoader qtJambiLoader;
    private final Object lock = new Object();
    private final List<Runnable> pending = new ArrayList<>();
    private final List<Op> pendingFallbacks = new ArrayList<>();
    private final Map<String, Owner> owners = new ConcurrentHashMap<>();
    private volatile State state = State.LOADING;
    private volatile String description = "Qt layer starting";
    private volatile QCoreApplication app;
    private volatile QMainWindow mainWindow;
    private volatile Thread uiThread;
    private volatile boolean shutdown;
    private QtTheme theme; // UI thread
    private DarkTheme dark; // UI thread
    private WidgetBoards boards; // UI thread
    private final Owner widgetOwner;
    private int searchAttempts;
    private volatile java.util.function.LongSupplier serverTabs;

    private QtUiProvider(Logger logger, SwingUiProvider fallback, ClassLoader qtJambiLoader) {
        this.logger = logger;
        this.fallback = fallback;
        this.qtJambiLoader = qtJambiLoader;
        this.widgetOwner = new Owner("widgets", logger);
    }

    /** Entry point used by {@code com.github.ozanaaslan.ts3jbridge.runtime.ui.QtLayer} through reflection. Does not block. */
    public static UiProvider create(Logger logger, SwingUiProvider fallback, ClassLoader qtJambiLoader) {
        QtUiProvider provider = new QtUiProvider(logger, fallback, qtJambiLoader);
        Thread init = new Thread(provider::initialize, "ts3jbridge-qt-init");
        init.setDaemon(true);
        init.start();
        return provider;
    }

    @Override
    public void serverTabs(java.util.function.LongSupplier open) {
        serverTabs = open;
    }

    /** Has the client make a server tab without a server. 0 if that is not possible. */
    long openServerTab() {
        java.util.function.LongSupplier open = serverTabs;
        try {
            return open == null ? 0 : open.getAsLong();
        } catch (RuntimeException e) {
            logger.warn("The client did not open a server tab: {}", e.toString());
            return 0;
        }
    }

    /** Whether the client has Qt WebEngine and QtJambi's part for it is installed. */
    boolean hasBrowser() {
        try {
            Class.forName("io.qt.webengine.widgets.QWebEngineView", false, QtUiProvider.class.getClassLoader());
            String os = System.getProperty("os.name", "").toLowerCase(java.util.Locale.ROOT);
            return os.contains("mac") || java.nio.file.Files.exists(java.nio.file.Path.of(QCoreApplication.applicationDirPath(),
                    os.startsWith("win") ? "QtWebEngineProcess.exe" : "QtWebEngineProcess")) || System.getenv("QTWEBENGINEPROCESS_PATH") != null;
        } catch (ClassNotFoundException | LinkageError e) {
            return false;
        }
    }

    /** The client for Linux has a Qt without Vulkan; QtJambi's widgets only load if somebody else has that function. */
    private void addMissingParts() {
        for (String folder : System.getProperty("io.qt.library-path-override", "").split(java.io.File.pathSeparator)) {
            java.nio.file.Path parts = java.nio.file.Path.of(folder, "libts3jbridge_qtparts.so");
            if (java.nio.file.Files.exists(parts)) {
                QLibrary library = new QLibrary(parts.toString());
                library.setLoadHints(QLibrary.LoadHint.ExportExternalSymbolsHint); // visible for the libraries that follow
                if (!library.load()) {
                    logger.warn("Cannot load {}: {}", parts, library.errorString());
                }
            }
        }
    }

    /**
     * On Linux web pages are drawn without OpenGL. One page in a window makes Qt put the whole window together with OpenGL,
     * so every blinking cursor in TeamSpeak sends a full picture of it through XWayland to the desktop, and both use the
     * graphics card for it. Without it only the part that changed is sent. Whoever sets one of these keeps it.
     */
    private void drawWithoutOpenGl() {
        if (!System.getProperty("os.name", "").startsWith("Linux") || Boolean.getBoolean("ts3jbridge.opengl")) {
            return;
        }
        if (System.getenv("QT_QUICK_BACKEND") == null) {
            io.qt.QtUtilities.putenv("QT_QUICK_BACKEND", "software");
        }
        String flags = System.getenv("QTWEBENGINE_CHROMIUM_FLAGS");
        if (flags == null) {
            io.qt.QtUtilities.putenv("QTWEBENGINE_CHROMIUM_FLAGS", "--disable-gpu");
        }
    }

    private void initialize() {
        Thread.currentThread().setContextClassLoader(qtJambiLoader);
        long t0 = System.nanoTime();
        try {
            addMissingParts();
            drawWithoutOpenGl();
            QCoreApplication instance = QCoreApplication.instance();
            if (instance == null) {
                fail("the client has no QApplication");
                return;
            }
            app = instance;
            description = "TeamSpeak UI (Qt " + QLibraryInfo.version() + " via QtJambi)";
            logger.info("QtJambi attached to {} in {} ms", instance.metaObject().className(), (System.nanoTime() - t0) / 1_000_000);
            QMetaObject.invokeMethod(instance, this::findMainWindow, Qt.ConnectionType.QueuedConnection);
            java.nio.file.Path glue = java.nio.file.Path.of(QtUiProvider.class.getProtectionDomain().getCodeSource().getLocation().toURI());
            // <config of TeamSpeak>/plugins/ts3jbridge/lib/qt/ts3jbridge-qt.jar
            if (glue.getNameCount() > 6 && glue.getParent().endsWith("plugins/ts3jbridge/lib/qt")) {
                DarkTheme.write(java.nio.file.Path.of(QCoreApplication.applicationDirPath()), glue.getParent().resolve("../../../..").normalize(), logger);
            }
        } catch (Throwable t) {
            logger.error("QtJambi could not attach to the TeamSpeak client", t);
            fail(t.toString());
        }
    }

    /** UI thread. Retries until the client shows its main window. */
    private void findMainWindow() {
        if (shutdown) {
            return;
        }
        uiThread = Thread.currentThread();
        // QtJambi resolves Java classes for native events (QMouseEvent, QHideEvent, QString...) through the
        // calling thread's context class loader; the client's main thread would otherwise use the system one.
        uiThread.setContextClassLoader(qtJambiLoader);
        QMainWindow found = null;
        for (QWidget w : QApplication.topLevelWidgets()) {
            if (w instanceof QMainWindow mw && w.isVisible() && (found == null || "MainWindow".equals(w.metaObject().className()))) {
                found = mw;
            }
        }
        if (found == null) {
            if (++searchAttempts < 480) {
                QtThread.later(250, null, this::findMainWindow);
            } else {
                fail("the TeamSpeak main window did not appear");
            }
            return;
        }
        mainWindow = found;
        if (!System.getProperty("os.name", "").startsWith("Linux")) { // there Qt only has a dialog of its own
            com.github.ozanaaslan.ts3jbridge.api.ui.FilePicker.use(this::files);
        }
        List<Runnable> ready;
        synchronized (lock) {
            state = State.READY;
            ready = new ArrayList<>(pending);
            pending.clear();
            pendingFallbacks.clear();
        }
        try {
            dark = DarkTheme.start(found, logger);
        } catch (Throwable t) {
            logger.warn("Could not prepare the dark design", t);
        }
        try {
            theme = QtTheme.start(found, logger);
        } catch (Throwable t) {
            logger.warn("Could not read TeamSpeak's colours: {}", t.toString());
        }
        primeSignals();
        logger.info("Found the TeamSpeak main window; {} queued UI change(s)", ready.size());
        ready.forEach(Runnable::run);
    }

    /**
     * UI thread, once: emits a signal from Java into a Java slot before any real connection is made.
     * Without this, slots connected during this first UI-thread callback never receive signals that
     * TeamSpeak emits natively (verified: toolbar/menu clicks were lost until something like this ran).
     */
    private void primeSignals() {
        int[] hits = new int[1];
        io.qt.widgets.QAction probe = new io.qt.widgets.QAction("ts3jbridge-probe", null);
        probe.triggered.connect(Slots.run(() -> hits[0]++));
        probe.trigger();
        probe.dispose();
        logger.debug("Signal priming: {}", hits[0]);
    }

    private void fail(String reason) {
        List<Op> fallbacks;
        synchronized (lock) {
            if (state == State.FAILED) {
                return;
            }
            state = State.FAILED;
            description = fallback.describe() + " - Qt layer: " + reason;
            fallbacks = new ArrayList<>(pendingFallbacks);
            pending.clear();
            pendingFallbacks.clear();
        }
        logger.error("TeamSpeak UI not available ({}); module windows open as plain Swing windows", reason);
        for (Op op : fallbacks) {
            try {
                op.fallback();
            } catch (Throwable t) {
                logger.warn("UI fallback failed", t);
            }
        }
    }

    // ---- scheduling -------------------------------------------------------

    /** Applies {@code op} on the UI thread once the main window is known (or its fallback if Qt failed). */
    void submit(Owner owner, Op op) {
        Runnable run = () -> {
            if (shutdown || owner.removed) {
                return;
            }
            try {
                op.apply(mainWindow);
            } catch (Throwable t) {
                owner.logger.warn("UI change failed: {}", t.toString(), t);
            }
        };
        boolean failed = false;
        synchronized (lock) {
            if (shutdown) {
                return;
            }
            switch (state) {
                case LOADING -> {
                    pending.add(run);
                    pendingFallbacks.add(op);
                    return;
                }
                case FAILED -> failed = true;
                case READY -> post(run);
            }
        }
        if (failed && !owner.removed) {
            op.fallback();
        }
    }

    /** Runs on the UI thread later (in order with other posted work). */
    void post(Runnable r) {
        QCoreApplication a = app;
        if (a != null) {
            QMetaObject.invokeMethod(a, () -> {
                if (!shutdown) {
                    r.run();
                }
            }, Qt.ConnectionType.QueuedConnection);
        }
    }

    boolean ready() {
        return state == State.READY;
    }

    QCoreApplication application() {
        return app;
    }

    QMainWindow main() {
        return mainWindow;
    }

    boolean failed() {
        return state == State.FAILED;
    }

    boolean onUiThread() {
        return Thread.currentThread() == uiThread;
    }

    /** Runs a module callback, logging instead of propagating failures. */
    static void call(Owner owner, Runnable callback) {
        if (callback == null || owner.removed) {
            return;
        }
        try {
            callback.run();
        } catch (Throwable t) {
            owner.logger.error("UI callback failed", t);
        }
    }

    /** UI thread, shutdown only: runs Swing work and keeps the Qt event loop alive while waiting (cross-thread window messages). */
    static void runOnSwingAndPump(Runnable r, long timeoutMs) {
        CountDownLatch done = new CountDownLatch(1);
        EventQueue.invokeLater(() -> {
            try {
                r.run();
            } finally {
                done.countDown();
            }
        });
        long end = System.nanoTime() + TimeUnit.MILLISECONDS.toNanos(timeoutMs);
        try {
            while (done.getCount() > 0 && System.nanoTime() < end) {
                QCoreApplication.processEvents();
                done.await(5, TimeUnit.MILLISECONDS);
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }

    // ---- UiProvider -------------------------------------------------------

    @Override
    public Ui forOwner(String owner, Logger ownerLogger) {
        Owner o = owners.computeIfAbsent(owner, id -> new Owner(id, ownerLogger));
        return new QtUi(this, o);
    }

    @Override
    public void showWidgets(com.github.ozanaaslan.ts3jbridge.runtime.widget.WidgetRegistry registry) {
        submit(widgetOwner, main -> {
            boards = new WidgetBoards(main, registry, logger);
            boards.start();
        });
    }

    @Override
    public void editWidgets() {
        submit(widgetOwner, main -> boards.toggleEdit());
    }

    @Override
    public void removeOwner(String owner) {
        fallback.removeOwner(owner);
        Owner o = owners.remove(owner);
        if (o == null) {
            return;
        }
        o.removed = true;
        if (state == State.READY) {
            post(() -> disposeAll(o, false));
        }
    }

    private static void disposeAll(Owner o, boolean shuttingDown) {
        List<Element> elements = new ArrayList<>(o.elements);
        o.elements.clear();
        Collections.reverse(elements);
        for (Element e : elements) {
            try {
                e.dispose(shuttingDown);
            } catch (Throwable t) {
                o.logger.warn("Removing a UI element failed: {}", t.toString());
            }
        }
    }

    /** The file dialog of the system. Not on the UI thread of TeamSpeak, unless that is the one that asks. */
    private List<java.nio.file.Path> files(com.github.ozanaaslan.ts3jbridge.api.ui.FilePicker.Request r) throws Exception {
        java.util.concurrent.FutureTask<List<java.nio.file.Path>> task = new java.util.concurrent.FutureTask<>(() -> {
            io.qt.widgets.QWidget active = io.qt.widgets.QApplication.activeWindow();
            io.qt.widgets.QWidget over = active == null ? mainWindow : active;
            String filter = r.endings().isEmpty() ? "" : r.kind() + " (" + String.join(" ", r.endings().stream().map(e -> "*." + e).toList()) + ")";
            String start = r.start() == null ? "" : r.start().toString();
            List<String> chosen;
            if (r.save()) {
                var one = io.qt.widgets.QFileDialog.getSaveFileName(over, r.title(), start, filter);
                chosen = one == null || one.result == null ? List.of() : List.of(one.result);
            } else if (r.many()) {
                var all = io.qt.widgets.QFileDialog.getOpenFileNames(over, r.title(), start, filter);
                chosen = all == null || all.result == null ? List.of() : List.copyOf(all.result);
            } else {
                var one = io.qt.widgets.QFileDialog.getOpenFileName(over, r.title(), start, filter);
                chosen = one == null || one.result == null ? List.of() : List.of(one.result);
            }
            return chosen.stream().filter(c -> !c.isEmpty()).map(java.nio.file.Path::of).toList();
        });
        if (onUiThread()) {
            task.run();
        } else {
            QtThread.post(null, task);
        }
        return task.get();
    }

    @Override
    public void shutdown() {
        com.github.ozanaaslan.ts3jbridge.api.ui.FilePicker.use(r -> null);
        List<Owner> all = new ArrayList<>(owners.values());
        owners.clear();
        all.forEach(o -> o.removed = true);
        if (state == State.READY) {
            Runnable removeAll = () -> {
                if (theme != null) {
                    theme.stop();
                    theme = null;
                }
                if (boards != null) {
                    boards.stop();
                    boards = null;
                }
                all.forEach(o -> disposeAll(o, true));
                if (dark != null) {
                    dark.stop();
                    dark = null;
                }
            };
            if (onUiThread()) {
                removeAll.run();
            } else {
                CountDownLatch done = new CountDownLatch(1);
                post(() -> {
                    try {
                        removeAll.run();
                    } finally {
                        done.countDown();
                    }
                });
                try {
                    if (!done.await(5, TimeUnit.SECONDS)) {
                        logger.warn("Timed out removing UI elements");
                    }
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                }
            }
        }
        shutdown = true;
        QtThread.close();
        fallback.shutdown();
    }

    @Override
    public boolean isAvailable() {
        return state != State.FAILED;
    }

    @Override
    public String describe() {
        return state == State.LOADING ? description + " (starting)" : description;
    }

    // ---- helpers shared by handles --------------------------------------

    /** Visible text without mnemonic markers, for matching menu titles. */
    static String plain(String text) {
        if (text == null) {
            return "";
        }
        return text.replace("&&", "\u0000").replace("&", "").replace("\u0000", "&").replace("…", "").replace("...", "").strip();
    }

    /** A menu of the menu bar by visible titles (case-insensitive), or null. */
    static QMenu findMenu(QMainWindow main, List<String> path) {
        QMenu current = null;
        List<io.qt.widgets.QAction> actions = main.menuBar().actions();
        for (String title : path) {
            QMenu next = null;
            for (io.qt.widgets.QAction a : actions) {
                if (a.menu() != null && plain(a.text()).equalsIgnoreCase(plain(title))) {
                    next = a.menu();
                    break;
                }
            }
            if (next == null) {
                return null;
            }
            current = next;
            actions = next.actions();
        }
        return current;
    }

    private ButtonMenu microphoneMenu; // UI thread
    private ButtonMenu speakerMenu; // UI thread
    private Bubbles bubbles; // UI thread

    ButtonMenu microphoneMenu(QMainWindow main) {
        if (microphoneMenu == null) {
            microphoneMenu = new ButtonMenu(main, "Ts3jbridgeMicrophoneMenu", ButtonMenu::microphone);
        }
        return microphoneMenu;
    }

    ButtonMenu speakerMenu(QMainWindow main) {
        if (speakerMenu == null) {
            speakerMenu = new ButtonMenu(main, "Ts3jbridgeSpeakerMenu", ButtonMenu::speaker);
        }
        return speakerMenu;
    }

    void releaseButtonMenu(ButtonMenu menu) {
        if (menu.release()) {
            microphoneMenu = microphoneMenu == menu ? null : microphoneMenu;
            speakerMenu = speakerMenu == menu ? null : speakerMenu;
        }
    }

    Bubbles bubbles(QMainWindow main) {
        if (bubbles == null) {
            bubbles = new Bubbles(main, logger);
        }
        return bubbles;
    }

    /** An action by menu path (last element is the entry), or null. */
    static io.qt.widgets.QAction findAction(QMainWindow main, List<String> path) {
        if (path.size() < 2) {
            return null;
        }
        QMenu menu = findMenu(main, path.subList(0, path.size() - 1));
        if (menu == null) {
            return null;
        }
        String last = plain(path.get(path.size() - 1));
        for (io.qt.widgets.QAction a : menu.actions()) {
            if (!a.isSeparator() && plain(a.text()).equalsIgnoreCase(last)) {
                return a;
            }
        }
        return null;
    }

    static boolean alive(QObject o) {
        return o != null && !o.isDisposed();
    }

    /** Outline of the main window for {@code Ui.describe()}. */
    static String outline(QMainWindow main) {
        StringBuilder sb = new StringBuilder();
        sb.append("Menu bar:\n");
        for (io.qt.widgets.QAction top : main.menuBar().actions()) {
            sb.append("  [").append(plain(top.text())).append("]\n");
            if (top.menu() != null) {
                for (io.qt.widgets.QAction a : top.menu().actions()) {
                    if (!a.isSeparator()) {
                        sb.append("      ").append(plain(a.text())).append(a.menu() != null ? " >" : "").append('\n');
                    }
                }
            }
        }
        sb.append("Widgets:\n");
        dump(main, 1, sb, new int[] {0});
        return sb.toString();
    }

    private static void dump(QObject o, int depth, StringBuilder out, int[] count) {
        if (count[0] > 2000 || depth > 16) {
            return;
        }
        if (o instanceof QWidget w) {
            if (o instanceof QMenu || (!w.isVisible() && w.isWindow())) {
                return;
            }
            count[0]++;
            String name = o.objectName();
            out.append("  ".repeat(depth)).append(o.metaObject().className());
            if (name != null && !name.isEmpty()) {
                out.append(" '").append(name).append('\'');
            }
            out.append(w.isVisible() ? "" : " (hidden)").append(' ').append(w.width()).append('x').append(w.height()).append('\n');
        }
        for (QObject c : o.children()) {
            dump(c, depth + 1, out, count);
        }
    }
}
