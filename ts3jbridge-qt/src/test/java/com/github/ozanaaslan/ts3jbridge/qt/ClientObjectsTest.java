package com.github.ozanaaslan.ts3jbridge.qt;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.github.ozanaaslan.ts3jbridge.api.log.Logger;
import com.github.ozanaaslan.ts3jbridge.api.ui.ClientObject;
import com.github.ozanaaslan.ts3jbridge.api.ui.ClientObjects;
import com.github.ozanaaslan.ts3jbridge.api.ui.ItemRow;
import com.github.ozanaaslan.ts3jbridge.runtime.ui.SwingUiProvider;
import com.github.ozanaaslan.ts3jbridge.runtime.ui.UiProvider;
import io.qt.core.QCoreApplication;
import io.qt.core.Qt;
import io.qt.gui.QStandardItem;
import io.qt.gui.QStandardItemModel;
import io.qt.widgets.QApplication;
import io.qt.widgets.QLabel;
import io.qt.widgets.QLineEdit;
import io.qt.widgets.QMainWindow;
import io.qt.widgets.QPushButton;
import io.qt.widgets.QTreeView;
import io.qt.widgets.QVBoxLayout;
import io.qt.widgets.QWidget;
import java.io.File;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Enumeration;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.function.BooleanSupplier;
import java.util.jar.JarFile;
import java.util.zip.ZipEntry;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/** Runs the Qt layer in a small Qt program of its own that uses the libraries of the installed client. Shows nothing on screen. */
class ClientObjectsTest {

    private static final List<String> LOG = new ArrayList<>();
    private static final Logger LOGGER = new Logger() {
        @Override
        public void log(Level level, String message, Object... args) {
            String text = level + " " + message + " " + java.util.Arrays.toString(args);
            System.out.println(text);
            if (level.compareTo(Level.WARN) >= 0) {
                LOG.add(text);
            }
        }

        @Override
        public String name() {
            return "test";
        }
    };

    private static UiProvider provider;
    private static QMainWindow window;
    private static QPushButton button;
    private static QLineEdit line;
    private static QLabel label;
    private static QTreeView tree;
    private static io.qt.widgets.QTabWidget servers;
    private static io.qt.widgets.QTextEdit input;
    private static final int[] clicks = new int[1];

    private ClientObjects objects;

    @BeforeAll
    static void startQt() throws Exception {
        Path client = client();
        Assumptions.assumeTrue(client != null, "no TeamSpeak client installed");
        Path natives = Files.createDirectories(Path.of("target", "qtjambi-natives").toAbsolutePath());
        for (String entry : System.getProperty("java.class.path").split(File.pathSeparator)) {
            if (entry.contains("qtjambi-native")) {
                extract(entry, natives);
            }
        }
        System.setProperty("io.qt.library-path-override", client + File.pathSeparator + natives);
        System.setProperty("io.qt.no-native-deployment", "true");
        QCoreApplication.setLibraryPaths(List.of(client.toString()));
        QApplication.initialize(new String[] {"test"});

        window = new QMainWindow();
        window.setAttribute(Qt.WidgetAttribute.WA_DontShowOnScreen);
        QWidget content = new QWidget();
        QVBoxLayout layout = new QVBoxLayout(content);
        button = new QPushButton("Kick");
        button.setObjectName("kick");
        button.clicked.connect(Slots.run(() -> clicks[0]++));
        line = new QLineEdit();
        label = new QLabel("before");
        tree = new QTreeView();
        QStandardItemModel model = new QStandardItemModel(tree);
        QStandardItem lobby = new QStandardItem("Lobby");
        lobby.appendRow(new QStandardItem("Games"));
        model.appendRow(lobby);
        model.setItem(0, 1, new QStandardItem("3"));
        tree.setModel(model);
        tree.setEditTriggers(io.qt.widgets.QAbstractItemView.EditTrigger.NoEditTriggers);
        for (QWidget w : List.of(button, line, label, tree)) {
            layout.addWidget(w);
        }
        servers = new io.qt.widgets.QTabWidget();
        servers.setObjectName("ServerViewManager");
        servers.addTab(new QWidget(), "Server");
        QWidget below = new QWidget();
        QVBoxLayout belowLayout = new QVBoxLayout(below);
        io.qt.widgets.QTabWidget chats = new io.qt.widgets.QTabWidget();
        chats.setObjectName("ChatTabWidget");
        input = new io.qt.widgets.QTextEdit();
        input.setObjectName("ChatLineEdit");
        belowLayout.addWidget(chats);
        belowLayout.addWidget(input);
        layout.addWidget(servers);
        layout.addWidget(below);
        window.setCentralWidget(content);
        io.qt.widgets.QToolBar bar = window.addToolBar("Main");
        bar.addAction("Abwesend").setCheckable(true); // a client in another language: found by its place
        bar.widgetForAction(bar.actions().get(0)).setObjectName("AwayButton");
        bar.addAction("Mikrofon aktivieren");
        bar.addAction("Mikrofon stumm").setCheckable(true);
        bar.addAction("Lautsprecher stumm").setCheckable(true);
        bar.widgetForAction(bar.actions().get(3)).setObjectName("SpeakerMuteButton");
        window.show();

        provider = QtUiProvider.create(LOGGER, new SwingUiProvider("test"), ClientObjectsTest.class.getClassLoader());
        pump(() -> provider.forOwner("probe", LOGGER).isAvailable());
    }

    private static Path client() {
        List<String> places = new ArrayList<>();
        places.add(System.getProperty("ts3.client.dir"));
        places.add(System.getenv("LOCALAPPDATA") + "\\Programs\\TeamSpeak 3 Client");
        places.add(System.getenv("ProgramFiles") + "\\TeamSpeak 3 Client");
        for (String p : places) {
            if (p != null && File.separatorChar == '\\' && Files.exists(Path.of(p, "Qt5Core.dll"))) {
                return Path.of(p);
            }
        }
        return null;
    }

    private static void extract(String jar, Path to) throws Exception {
        try (JarFile file = new JarFile(jar)) {
            for (Enumeration<? extends ZipEntry> e = file.entries(); e.hasMoreElements();) {
                ZipEntry entry = e.nextElement();
                if (entry.getName().endsWith(".dll")) {
                    Path target = to.resolve(Path.of(entry.getName()).getFileName());
                    if (!Files.exists(target)) {
                        try (InputStream in = file.getInputStream(entry)) {
                            Files.copy(in, target);
                        }
                    }
                }
            }
        }
    }

    private static void pump(BooleanSupplier done) throws InterruptedException {
        long end = System.nanoTime() + 5_000_000_000L;
        while (!done.getAsBoolean() && System.nanoTime() < end) {
            QCoreApplication.processEvents();
            Thread.sleep(2);
        }
        assertTrue(done.getAsBoolean(), "timed out; log: " + LOG);
    }

    private static <T> T get(CompletableFuture<T> f) throws Exception {
        pump(f::isDone);
        QCoreApplication.processEvents(); // input runs as an event of its own
        QCoreApplication.processEvents();
        return f.get();
    }

    private ClientObject first(String className) throws Exception {
        return get(objects.first(className)).orElseThrow();
    }

    @BeforeEach
    void newOwner() {
        LOG.clear();
        clicks[0] = 0;
        objects = provider.forOwner("module", LOGGER).objects();
    }

    @Test
    void microphoneMenuIsSharedAndGoesAway() throws Exception {
        io.qt.widgets.QToolBar bar = window.findChild(io.qt.widgets.QToolBar.class);
        var mute = (io.qt.widgets.QToolButton) bar.widgetForAction(bar.actions().get(2));
        var before = mute.popupMode();
        List<Boolean> seen = new ArrayList<>();
        var tick = provider.forOwner("a", LOGGER).microphoneMenu().addCheck("Noise", true, seen::add);
        provider.forOwner("b", LOGGER).microphoneMenu().addAction("Other", () -> { });
        pump(() -> mute.menu() != null && mute.menu().actions().size() == 2);
        var entry = mute.menu().actions().get(0);
        assertTrue(entry.isChecked());
        entry.trigger();
        pump(() -> seen.equals(List.of(false)));
        assertFalse(entry.isChecked());
        tick.setText("Noise!"); // must not bring the old tick back
        pump(() -> entry.text().equals("Noise!"));
        assertFalse(entry.isChecked());
        tick.setChecked(true);
        pump(entry::isChecked);
        assertEquals(List.of(false), seen, "only clicks are reported");
        assertFalse(mute.isChecked(), "the microphone itself is left alone");
        provider.removeOwner("a");
        pump(() -> mute.menu().actions().size() == 1);
        provider.removeOwner("b");
        pump(() -> mute.menu() == null);
        assertEquals(before, mute.popupMode());
    }

    @Test
    void speakerMenuOfTeamSpeakIsKept() throws Exception {
        var speaker = window.findChild(io.qt.widgets.QToolButton.class, "SpeakerMuteButton");
        var own = new io.qt.widgets.QMenu(window); // TeamSpeak has one here
        own.addAction("Default");
        speaker.setMenu(own);
        provider.forOwner("a", LOGGER).speakerMenu().addCheck("Subtitles", true, on -> { });
        pump(() -> own.actions().size() == 2);
        assertEquals("Subtitles", own.actions().get(1).text());
        provider.removeOwner("a");
        pump(() -> own.actions().size() == 1);
        assertEquals(own, speaker.menu());
        speaker.setMenu(null);
    }

    @Test
    void nameIsFoundInTheTextOfARow() {
        assertTrue(Bubbles.contains("[Admin] Anna", "Anna"));
        assertTrue(Bubbles.contains("Annabell & Anna", "Anna"));
        assertFalse(Bubbles.contains("Annabell", "Anna"));
        assertFalse(Bubbles.contains("Lobby", "Anna"));
    }

    @AfterEach
    void removeOwner() {
        if (provider != null) {
            provider.removeOwner("module");
            QCoreApplication.processEvents();
        }
    }

    private void moduleStops() {
        provider.removeOwner("module");
        QCoreApplication.processEvents();
    }

    @Test
    void clickIsSeenAndCanBeCancelled() throws Exception {
        List<String> seen = new ArrayList<>();
        objects.intercept("QPushButton", "MouseButtonPress", e -> {
            seen.add(e.button() + " on " + e.target().objectName());
            e.cancel();
        });
        QCoreApplication.processEvents();
        Input.mouse(button, button.rect().center(), false);
        assertEquals(List.of("LeftButton on kick"), seen);
        assertEquals(0, clicks[0]);
        moduleStops();
        Input.mouse(button, button.rect().center(), false);
        assertEquals(1, clicks[0]);
        assertEquals(1, seen.size());
        assertEquals(List.of(), LOG);
    }

    @Test
    void closingAWindowCanBePrevented() throws Exception {
        first("QMainWindow").intercept("close", e -> e.cancel());
        QCoreApplication.processEvents();
        assertFalse(window.close());
        assertTrue(window.isVisible());
    }

    @Test
    void typingWorksAndPasswordsStayPrivate() throws Exception {
        List<String> keys = new ArrayList<>();
        ClientObject field = first("QLineEdit");
        field.intercept("KeyPress", e -> keys.add(e.key() + "/" + e.text()));
        get(field.type("hä"));
        assertEquals("hä", line.text());
        get(field.press("Ctrl+A"));
        get(field.press("Backspace"));
        assertEquals("", line.text());
        assertTrue(keys.contains("/h") && keys.contains("Ctrl+A/"), keys.toString());
        keys.clear();
        line.setEchoMode(QLineEdit.EchoMode.Password);
        get(field.type("x"));
        line.setEchoMode(QLineEdit.EchoMode.Normal);
        line.clear();
        assertEquals(List.of("/"), keys);
    }

    @Test
    void changesAreUndoneWhenTheModuleStops() throws Exception {
        ClientObjects other = provider.forOwner("other", LOGGER).objects();
        objects.change("QLabel", "text", "one");
        other.change("QLabel", "text", "two");
        objects.change("QPushButton", "visible", false);
        QCoreApplication.processEvents();
        assertEquals("two", label.text());
        assertTrue(button.isHidden());
        moduleStops();
        assertEquals("two", label.text());
        assertFalse(button.isHidden());
        provider.removeOwner("other");
        QCoreApplication.processEvents();
        assertEquals("before", label.text());
    }

    @Test
    void whatTheClientChangesItselfStays() throws Exception {
        objects.change("QLabel", "text", "mine");
        QCoreApplication.processEvents();
        label.setText("client");
        moduleStops();
        assertEquals("client", label.text());
        label.setText("before");
    }

    @Test
    void listsCanBeReadAndUsed() throws Exception {
        ClientObject view = first("QTreeView");
        List<ItemRow> rows = get(view.items());
        assertEquals(List.of("Lobby", "3"), rows.get(0).cells());
        assertEquals("Games", rows.get(0).children().get(0).text());
        assertTrue(get(view.selectItem(false, "Lobby", "Games")));
        assertEquals("Games", tree.currentIndex().data());
        assertFalse(get(view.selectItem(false, "Lobby", "Nope")));
        List<Object> activated = new ArrayList<>();
        view.on("doubleClicked", e -> activated.add(e.signal()));
        QCoreApplication.processEvents();
        assertTrue(get(view.selectItem(true, "Lobby")));
        assertEquals(1, activated.size());
    }

    @Test
    void buttonsCanBeClicked() throws Exception {
        get(first("QPushButton").click());
        assertEquals(1, clicks[0]);
    }

    @Test
    void mistakesAreExplained() throws Exception {
        objects.intercept("QLabel", "Klick", e -> {});
        QCoreApplication.processEvents();
        assertTrue(LOG.stream().anyMatch(l -> l.contains("unknown event type 'Klick'")), LOG.toString());
    }

    // ---- widgets ------------------------------------------------------------------------------

    private static void mouse(QWidget on, io.qt.core.QEvent.Type type, int x, int y) {
        var held = type == io.qt.core.QEvent.Type.MouseButtonRelease ? Qt.MouseButton.NoButton : Qt.MouseButton.LeftButton;
        var button = type == io.qt.core.QEvent.Type.MouseMove ? Qt.MouseButton.NoButton : Qt.MouseButton.LeftButton;
        // Global positions as if the widget had stayed where it was when the button went down.
        QCoreApplication.sendEvent(on, new io.qt.gui.QMouseEvent(type, new io.qt.core.QPointF(x, y), new io.qt.core.QPointF(1000 + x, 1000 + y),
                button, new Qt.MouseButtons(held), new Qt.KeyboardModifiers(Qt.KeyboardModifier.NoModifier)));
    }

    private static void drag(QWidget cover, int x, int y, int dx, int dy) {
        mouse(cover, io.qt.core.QEvent.Type.MouseButtonPress, x, y);
        mouse(cover, io.qt.core.QEvent.Type.MouseMove, x + dx / 2, y + dy / 2);
        mouse(cover, io.qt.core.QEvent.Type.MouseMove, x + dx, y + dy);
        mouse(cover, io.qt.core.QEvent.Type.MouseButtonRelease, x + dx, y + dy);
        for (int i = 0; i < 10; i++) {
            QCoreApplication.processEvents(); // drawing again is posted
        }
    }

    @Test
    void widgetsCanBeUsedMovedAndResized() throws Exception {
        PreviewWorld world = new PreviewWorld(text -> { });
        Path file = Files.createTempFile("widgets", ".properties");
        Files.delete(file);
        var registry = new com.github.ozanaaslan.ts3jbridge.runtime.widget.WidgetRegistry(world,
                new com.github.ozanaaslan.ts3jbridge.runtime.event.EventBusImpl().view("test", LOGGER), file, LOGGER);
        int[] n = new int[1];
        String[] typed = new String[1];
        var pictures = new java.awt.image.BufferedImage[] {new java.awt.image.BufferedImage(160, 80, 1), new java.awt.image.BufferedImage(60, 30, 1)};
        pictures[1].setRGB(5, 5, 0xFF8000);
        var widgets = registry.forOwner("m", LOGGER);
        widgets.add("a", "A", s -> com.github.ozanaaslan.ts3jbridge.api.widget.Element.button("n" + n[0], () -> n[0]++));
        widgets.add("b", "B", s -> com.github.ozanaaslan.ts3jbridge.api.widget.Element.column(
                com.github.ozanaaslan.ts3jbridge.api.widget.Element.input("name", t -> typed[0] = t), com.github.ozanaaslan.ts3jbridge.api.widget.Element.text("typed " + typed[0]),
                com.github.ozanaaslan.ts3jbridge.api.widget.Element.picture(pictures[Math.min(1, n[0])], 40)));
        String[] picked = {"two"};
        var lists = widgets.add("c", "C", s -> com.github.ozanaaslan.ts3jbridge.api.widget.Element.row(
                com.github.ozanaaslan.ts3jbridge.api.widget.Element.choice(List.of("one", "two", "three"), picked[0], v -> picked[0] = v),
                com.github.ozanaaslan.ts3jbridge.api.widget.Element.choice(List.of("me"), "me", null)));

        QWidget parent = new QWidget();
        parent.setAttribute(Qt.WidgetAttribute.WA_DontShowOnScreen);
        parent.resize(320, 600);
        QVBoxLayout layout = new QVBoxLayout(parent);
        layout.setContentsMargins(0, 0, 0, 0);
        layout.addWidget(new QLabel("info"));
        WidgetBoard board = new WidgetBoard(parent, registry, () -> { });
        layout.addWidget(board);
        registry.onChange(() -> QtThread.post(board, board::refresh));
        parent.show();
        board.refresh();

        // Using them
        pump(() -> board.findChild(QPushButton.class) != null && board.findChildren(QPushButton.class).stream().anyMatch(b -> b.text().equals("n0")));
        QPushButton roll = board.findChildren(QPushButton.class).stream().filter(b -> b.text().equals("n0")).findFirst().orElseThrow();
        roll.click();
        pump(() -> roll.text().equals("n1")); // the same button, changed
        QLabel drawn = board.findChildren(QLabel.class).stream().filter(l -> l.pixmap() != null && !l.pixmap().isNull()).findFirst().orElseThrow();
        assertEquals(40, drawn.pixmap().height()); // made smaller
        registry.updateAll();
        pump(() -> drawn.pixmap().height() == 30);
        assertEquals(0xFFFF8000, drawn.pixmap().toImage().pixel(5, 5));
        QLineEdit input = board.findChild(QLineEdit.class);
        input.setText("Eva");
        input.returnPressed.emit();
        pump(() -> board.findChildren(QLabel.class).stream().anyMatch(l -> l.text().equals("typed Eva")));
        input.setText("half typed");
        registry.updateAll();
        Thread.sleep(100);
        QCoreApplication.processEvents();
        assertEquals("half typed", board.findChild(QLineEdit.class).text());

        // Drop-down lists
        List<io.qt.widgets.QComboBox> combos = board.findChildren(io.qt.widgets.QComboBox.class);
        assertEquals(List.of("two", "me"), combos.stream().map(io.qt.widgets.QComboBox::currentText).toList());
        assertEquals(List.of(true, false), combos.stream().map(QWidget::isEnabled).toList());
        combos.get(0).textActivated.emit("three");
        pump(() -> combos.get(0).currentText().equals("three"));
        assertEquals("three", picked[0]);
        lists.remove();
        pump(() -> board.findChildren(QWidget.class, "Ts3jbridgeWidget").stream().filter(QWidget::isVisible).count() == 2);

        // Moving A below B
        board.setEditing(true);
        QCoreApplication.processEvents();
        List<QWidget> boxes = board.findChildren(QWidget.class, "Ts3jbridgeWidget");
        assertEquals(2, boxes.size());
        QWidget a = boxes.get(0).y() < boxes.get(1).y() ? boxes.get(0) : boxes.get(1);
        QWidget b = a == boxes.get(0) ? boxes.get(1) : boxes.get(0);
        drag(a.findChild(QWidget.class, "Ts3jbridgeWidgetCover"), 30, 10, 0, 200);
        pump(() -> a.y() > b.y());
        assertEquals(b.y() + b.height() + 4, a.y());

        // Making A half as wide and B's right half free: they end up side by side
        QWidget coverA = a.findChild(QWidget.class, "Ts3jbridgeWidgetCover");
        drag(coverA, a.width() - 3, a.height() - 3, -a.width() / 2, 0);
        pump(() -> a.width() < 170);
        QWidget coverB = b.findChild(QWidget.class, "Ts3jbridgeWidgetCover");
        drag(coverB, b.width() - 3, b.height() - 3, -b.width() / 2, 0);
        pump(() -> b.width() < 170);
        drag(coverA, 20, 10, 170, -200);
        pump(() -> a.y() == b.y() && a.x() > b.x() + b.width());

        // Remembered in the file
        assertTrue(Files.readString(file).contains("m/a=3,0,3,0"), Files.readString(file));
        registry.removeOwner("m");
        pump(() -> board.findChildren(QWidget.class, "Ts3jbridgeWidget").stream().noneMatch(QWidget::isVisible));
        board.detach();
        parent.dispose();
        Files.deleteIfExists(file);
        assertTrue(LOG.isEmpty(), LOG.toString());
    }

    @Test
    void draggingAPanelOutIsNotClosingIt() throws Exception {
        int[] closed = new int[1];
        PanelDock dock = new PanelDock("Panel", window, () -> closed[0]++);
        dock.setAttribute(Qt.WidgetAttribute.WA_DontShowOnScreen);
        window.addDockWidget(Qt.DockWidgetArea.RightDockWidgetArea, dock);
        dock.show();
        dock.setFloating(true); // Qt hides it for a moment, as at the start of a drag
        boolean[] later = new boolean[1];
        QtThread.post(null, () -> later[0] = true);
        pump(() -> later[0]);
        assertEquals(0, closed[0]);
        dock.setVisibleQuietly(false);
        dock.show();
        dock.close();
        pump(() -> closed[0] > 0);
        assertEquals(1, closed[0]);
        window.removeDockWidget(dock);
        dock.dispose();
    }

    private static void press(QWidget on, io.qt.core.Qt.MouseButton which, io.qt.core.QPoint at) {
        for (io.qt.core.QEvent.Type type : List.of(io.qt.core.QEvent.Type.MouseButtonPress, io.qt.core.QEvent.Type.MouseButtonRelease)) {
            QCoreApplication.sendEvent(on, new io.qt.gui.QMouseEvent(type, new io.qt.core.QPointF(at), new io.qt.core.QPointF(on.mapToGlobal(at)), which,
                    new Qt.MouseButtons(which), new Qt.KeyboardModifiers()));
        }
    }

    private static void enter(String text) {
        input.setPlainText(text);
        QCoreApplication.sendEvent(input, new io.qt.gui.QKeyEvent(io.qt.core.QEvent.Type.KeyPress, Qt.Key.Key_Return.value(), new Qt.KeyboardModifiers(), "\r"));
    }

    @Test
    void aTabLikeAServer() throws Exception {
        List<String> got = new ArrayList<>();
        com.github.ozanaaslan.ts3jbridge.api.ui.ServerPage page = provider.forOwner("module", LOGGER).serverPage("R&D").show()
                .onSend((chat, s) -> got.add("send " + chat + s)).onMuteButton(s -> got.add("mute " + s)).onClose(() -> got.add("close")).onMenu(id -> List.of());
        page.setRows(List.of(new com.github.ozanaaslan.ts3jbridge.api.ui.ServerPage.Row("s", 0, com.github.ozanaaslan.ts3jbridge.api.ui.ServerPage.Icon.SERVER, "Root", false, java.util.Map.of("Since", "<now>")),
                new com.github.ozanaaslan.ts3jbridge.api.ui.ServerPage.Row("c", 1, com.github.ozanaaslan.ts3jbridge.api.ui.ServerPage.Icon.CHANNEL, "Talk", false, java.util.Map.of()),
                new com.github.ozanaaslan.ts3jbridge.api.ui.ServerPage.Row("me", 2, com.github.ozanaaslan.ts3jbridge.api.ui.ServerPage.Icon.SILENT, "Nova", true, java.util.Map.of())));
        page.message("Ben", false, "<b>x</b> https://a.example/?q=1&b").setMuted(true, false);
        pump(() -> servers.count() == 2 && servers.currentIndex() == 1);
        io.qt.widgets.QTreeWidget rows = servers.findChild(io.qt.widgets.QTreeWidget.class, "ServerTreeView");
        pump(() -> rows.topLevelItemCount() == 1 && rows.topLevelItem(0).child(0).child(0).text(0).equals("Nova"));
        io.qt.widgets.QTextBrowser info = servers.findChild(io.qt.widgets.QTextBrowser.class, "InfoFrame");
        assertTrue(info.toPlainText().contains("<now>"), info.toPlainText());
        io.qt.widgets.QTextBrowser log = window.findChild(io.qt.widgets.QTextBrowser.class, "ChatTab");
        pump(() -> log.toPlainText().contains("\"Ben\": <b>x</b> https://a.example/?q=1&b") && log.isVisible());
        assertEquals("R&&D", servers.tabText(1));

        io.qt.widgets.QToolBar bar = window.findChild(io.qt.widgets.QToolBar.class);
        QWidget mic = bar.widgetForAction(bar.actions().get(2));
        pump(() -> ((io.qt.widgets.QToolButton) mic).isChecked());
        press(mic, Qt.MouseButton.LeftButton, mic.rect().center());
        assertFalse(bar.actions().get(2).isChecked()); // TeamSpeak's own stays as it is
        press(servers.tabBar(), Qt.MouseButton.MiddleButton, servers.tabBar().tabRect(1).center());
        enter("hello");
        assertEquals(List.of("mute false", "close", "send hello"), got);
        assertEquals("", input.toPlainText());

        // more tabs in the chat
        page.onChat(id -> got.add("front " + id)).openChat("channel", com.github.ozanaaslan.ts3jbridge.api.ui.ServerPage.Icon.CHANNEL, "Talk", true)
                .openChat("p1", com.github.ozanaaslan.ts3jbridge.api.ui.ServerPage.Icon.SILENT, "Ben", false).message("p1", "Ben", false, "psst");
        io.qt.widgets.QTabWidget chatTabs = (io.qt.widgets.QTabWidget) log.parentWidget().parentWidget();
        pump(() -> chatTabs.count() == 3 && chatTabs.currentIndex() == 1 && ((io.qt.widgets.QTextBrowser) chatTabs.widget(2)).toPlainText().contains("psst"));
        assertFalse(log.toPlainText().contains("psst"));
        assertTrue(chatTabs.tabBar().tabTextColor(2).isValid()); // something new there
        enter("in the channel");
        page.event(com.github.ozanaaslan.ts3jbridge.api.ui.ServerPage.Tone.BAD, "No right");
        pump(() -> log.toPlainText().contains("No right") && ((io.qt.widgets.QTextBrowser) chatTabs.widget(1)).toPlainText().contains("No right"));
        page.openChat("p1", com.github.ozanaaslan.ts3jbridge.api.ui.ServerPage.Icon.SILENT, "Benny", true);
        pump(() -> chatTabs.currentIndex() == 2 && chatTabs.tabText(2).equals("Benny") && !chatTabs.tabBar().tabTextColor(2).isValid());
        chatTabs.tabCloseRequested.emit(2);
        pump(() -> chatTabs.count() == 2);
        chatTabs.setCurrentIndex(0);
        assertEquals(List.of("front channel", "send channelin the channel", "front p1", "front channel", "front "), got.subList(3, got.size()));
        got.subList(3, got.size()).clear();

        servers.setCurrentIndex(0);
        assertFalse(log.isVisible());
        assertFalse(((io.qt.widgets.QToolButton) mic).isChecked());
        enter("for the server");
        press(mic, Qt.MouseButton.LeftButton, mic.rect().center());
        assertTrue(bar.actions().get(2).isChecked());
        bar.actions().get(2).setChecked(false);
        assertEquals(3, got.size());
        page.remove();
        pump(() -> servers.count() == 1);
        assertEquals(List.of(), LOG);
    }
}
