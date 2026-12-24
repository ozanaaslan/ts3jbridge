package com.github.ozanaaslan.ts3jbridge.qt;

import com.github.ozanaaslan.ts3jbridge.api.audio.Audio;
import com.github.ozanaaslan.ts3jbridge.api.event.EventBus;
import com.github.ozanaaslan.ts3jbridge.api.event.sdk.ClientMoveEvent;
import com.github.ozanaaslan.ts3jbridge.api.event.sdk.PluginCommandEvent;
import com.github.ozanaaslan.ts3jbridge.api.event.sdk.TextMessageEvent;
import com.github.ozanaaslan.ts3jbridge.api.hook.Hooks;
import com.github.ozanaaslan.ts3jbridge.api.log.Logger;
import com.github.ozanaaslan.ts3jbridge.api.module.ModuleState;
import com.github.ozanaaslan.ts3jbridge.api.sdk.TextMessageTargetMode;
import com.github.ozanaaslan.ts3jbridge.api.sdk.Visibility;
import com.github.ozanaaslan.ts3jbridge.api.ui.Ui;
import com.github.ozanaaslan.ts3jbridge.api.widget.Widgets;
import com.github.ozanaaslan.ts3jbridge.runtime.audio.AudioRegistry;
import com.github.ozanaaslan.ts3jbridge.runtime.event.ClientEvents;
import com.github.ozanaaslan.ts3jbridge.runtime.event.EventBusImpl;
import com.github.ozanaaslan.ts3jbridge.runtime.hook.HookRegistry;
import com.github.ozanaaslan.ts3jbridge.runtime.log.RuntimeLog;
import com.github.ozanaaslan.ts3jbridge.runtime.module.ModuleManager;
import com.github.ozanaaslan.ts3jbridge.runtime.ui.SwingUiProvider;
import com.github.ozanaaslan.ts3jbridge.runtime.ui.UiProvider;
import com.github.ozanaaslan.ts3jbridge.runtime.widget.WidgetRegistry;
import io.qt.core.QCoreApplication;
import io.qt.core.Qt;
import io.qt.core.QObject;
import io.qt.core.QEvent;
import io.qt.gui.QKeyEvent;
import io.qt.widgets.QTextEdit;
import io.qt.widgets.QApplication;
import io.qt.widgets.QLabel;
import io.qt.widgets.QListWidget;
import io.qt.widgets.QMainWindow;
import io.qt.widgets.QSplitter;
import io.qt.widgets.QTabWidget;
import io.qt.widgets.QTextBrowser;
import io.qt.widgets.QToolBar;
import io.qt.widgets.QVBoxLayout;
import io.qt.widgets.QWidget;
import java.io.File;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.Enumeration;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.jar.JarFile;
import java.util.stream.Stream;
import java.util.zip.ZipEntry;

/**
 * Shows modules in a small stand-in for the TeamSpeak window, without TeamSpeak running: an invented
 * server, a chat line for commands, and the real widget area. Files are loaded again when they are
 * saved. Uses the Qt libraries of the installed client.
 *
 * <pre>preview.cmd my-widget.js [more files] [--shot picture.png] [--edit]</pre>
 */
public final class Preview {

    private final PreviewWorld world = new PreviewWorld(this::chat);
    private final EventBusImpl bus = new EventBusImpl();
    private final Map<Path, Long> files = new LinkedHashMap<>();
    private QMainWindow window;
    private QTextBrowser chatView;
    private QListWidget tree;
    private ModuleManager modules;
    private UiProvider ui;

    private Preview() {}

    public static void main(String[] args) throws Exception {
        List<Path> files = new ArrayList<>();
        Path shot = null;
        boolean edit = false;
        for (int i = 0; i < args.length; i++) {
            if (args[i].equals("--shot") && i + 1 < args.length) {
                shot = Path.of(args[++i]).toAbsolutePath();
            } else if (args[i].equals("--edit")) {
                edit = true;
            } else {
                Path file = Path.of(args[i]).toAbsolutePath();
                if (!Files.isRegularFile(file)) {
                    System.err.println("No such file: " + file);
                    System.exit(2);
                }
                files.add(file);
            }
        }
        if (files.isEmpty()) {
            System.err.println("Usage: preview <module.js or module.jar> [more modules]");
            System.exit(2);
        }
        Path client = client();
        if (client == null) {
            System.err.println("The preview uses the Qt libraries of the TeamSpeak 3 client, which was not found. "
                    + "Set its folder with -Dts3.client.dir=...");
            System.exit(2);
        }
        System.setProperty("sun.java2d.d3d", "false"); // as in the client
        System.setProperty("sun.awt.noerasebackground", "true");
        startQt(client);
        new Preview().run(files, shot, edit);
        System.exit(0); // module threads may still run
    }

    static Path client() {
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

    private static Path home() {
        return Path.of(System.getProperty("java.io.tmpdir"), "ts3jbridge-preview");
    }

    private static void startQt(Path client) throws Exception {
        Path natives = Files.createDirectories(home().resolve("natives"));
        for (String entry : System.getProperty("java.class.path").split(File.pathSeparator)) {
            if (entry.contains("qtjambi") && entry.contains("native")) {
                try (JarFile jar = new JarFile(entry)) {
                    for (Enumeration<? extends ZipEntry> e = jar.entries(); e.hasMoreElements();) {
                        ZipEntry item = e.nextElement();
                        if (item.getName().endsWith(".dll")) {
                            Path target = natives.resolve(Path.of(item.getName()).getFileName().toString());
                            if (!Files.exists(target) || Files.size(target) != item.getSize()) {
                                try (InputStream in = jar.getInputStream(item)) {
                                    Files.copy(in, target, StandardCopyOption.REPLACE_EXISTING);
                                }
                            }
                        }
                    }
                }
            }
        }
        System.setProperty("io.qt.library-path-override", client + File.pathSeparator + natives);
        System.setProperty("io.qt.no-native-deployment", "true");
        QCoreApplication.setAttribute(io.qt.core.Qt.ApplicationAttribute.AA_ShareOpenGLContexts); // as in the client, for its browser
        QCoreApplication.setLibraryPaths(List.of(client.toString()));
        QApplication.initialize(new String[] {"ts3jbridge-preview"});
    }

    private void run(List<Path> moduleFiles, Path shot, boolean edit) throws Exception {
        buildWindow(shot != null);
        Path base = home().resolve("run");
        Path moduleDir = Files.createDirectories(base.resolve("modules"));
        try (Stream<Path> old = Files.list(moduleDir)) {
            for (Path p : old.toList()) {
                Files.delete(p); // copies made by an earlier preview
            }
        }
        copyScriptLayer(base);
        RuntimeLog log = new RuntimeLog(Files.createDirectories(base.resolve("logs")), false);
        Logger logger = log.logger("preview");
        Path config = Files.createDirectories(base.resolve("config"));
        EventBus events = bus.view("ts3jbridge", logger);
        ui = QtUiProvider.create(logger, new SwingUiProvider("preview"), Preview.class.getClassLoader());
        HookRegistry hooks = new HookRegistry(world, events);
        AudioRegistry audio = new AudioRegistry(world, events);
        WidgetRegistry widgets = new WidgetRegistry(world, events, config.resolve("widgets.properties"), logger);
        ClientEvents.install(world.servers(), events);
        world.onMoved((client, from, to) -> {
            showTree();
            bus.post(new ClientMoveEvent(PreviewWorld.SERVER, client, from, to,
                    from == 0 ? Visibility.ENTER_VISIBILITY.value() : to == 0 ? Visibility.LEAVE_VISIBILITY.value() : Visibility.RETAIN_VISIBILITY.value(), ""));
        });
        ui.showWidgets(widgets);
        link();
        modules = new ModuleManager(moduleDir, config, log, bus, world, new ModuleManager.UiHooks() {
            @Override
            public Ui forModule(String id, Logger l) {
                return ui.forOwner(id, l);
            }

            @Override
            public Hooks hooks(String id, Logger l) {
                return hooks.forOwner(id, l);
            }

            @Override
            public Audio audio(String id, EventBus moduleEvents, Logger l) {
                return audio.forOwner(id, moduleEvents, l);
            }

            @Override
            public Widgets widgets(String id, Logger l) {
                return widgets.forOwner(id, l);
            }

            @Override
            public void removeOwner(String id) {
                widgets.removeOwner(id);
                audio.removeOwner(id);
                hooks.removeOwner(id);
                ui.removeOwner(id);
            }

            @Override
            public ClassLoader qtLoader() {
                return Preview.class.getClassLoader();
            }
        });
        moduleFiles.forEach(f -> files.put(f, 0L));
        Thread watcher = new Thread(this::watch, "preview-files");
        watcher.setDaemon(true);
        watcher.start();
        if (edit) {
            ui.editWidgets();
        }
        if (shot != null) {
            QtThread.later(Integer.getInteger("shot.wait", 3000), window, () -> {
                System.out.println(window.grab().save(shot.toString()) ? "Saved " + shot : "Could not save " + shot);
                QApplication.quit();
            });
        }
        QApplication.exec();
        modules.disableAll();
    }

    /** Two previews on this computer meet on a server: the first one that starts waits for the other. */
    private void link() throws java.io.IOException {
        int port = Integer.getInteger("preview.link", 0);
        if (port == 0) {
            return;
        }
        java.net.Socket line;
        try {
            line = new java.net.Socket(java.net.InetAddress.getLoopbackAddress(), port);
        } catch (java.net.ConnectException first) {
            try (java.net.ServerSocket door = new java.net.ServerSocket(port, 1, java.net.InetAddress.getLoopbackAddress())) {
                line = door.accept();
            }
        }
        java.io.DataOutputStream out = new java.io.DataOutputStream(line.getOutputStream());
        java.io.DataInputStream in = new java.io.DataInputStream(line.getInputStream());
        world.onSend((kind, text) -> {
            synchronized (out) {
                try {
                    out.writeInt(PreviewWorld.ME);
                    out.writeUTF(kind);
                    out.writeUTF(text);
                } catch (java.io.IOException e) {
                    // the other one was closed
                }
            }
            if (!kind.equals("command")) {
                message(kind, PreviewWorld.ME, text);
            }
        });
        Thread t = new Thread(() -> {
            try {
                while (true) {
                    int from = in.readInt();
                    String kind = in.readUTF();
                    String text = in.readUTF();
                    if (kind.equals("command")) {
                        bus.post(new PluginCommandEvent(PreviewWorld.SERVER, "ts3jbridge", text, from, world.name(from), "preview-" + from + "="));
                    } else {
                        message(kind, from, text);
                    }
                }
            } catch (java.io.IOException e) {
                chat("[i]The other preview was closed[/i]");
            }
        }, "preview-link");
        t.setDaemon(true);
        t.start();
    }

    private void message(String kind, int from, String text) {
        boolean direct = kind.equals("private");
        bus.post(new TextMessageEvent(PreviewWorld.SERVER, (direct ? TextMessageTargetMode.CLIENT : TextMessageTargetMode.CHANNEL).value(),
                direct && from == PreviewWorld.ME ? Integer.getInteger("preview.other", 3) : PreviewWorld.ME, from, world.name(from), "preview-" + from + "=", text, 0));
    }

    private void buildWindow(boolean hidden) {
        window = new QMainWindow();
        window.setWindowTitle("ts3jbridge preview");
        if (hidden) {
            window.setAttribute(Qt.WidgetAttribute.WA_DontShowOnScreen);
        }
        window.menuBar().addMenu("Plugins");
        window.menuBar().addMenu("Preview").addAction("Somebody joins / leaves").triggered.connect(Slots.run(world::visitor));

        // The same object names and nesting as in the client, so that the real code finds its places.
        QToolBar toolBar = window.addToolBar("Toolbar");
        toolBar.addAction("Away");
        toolBar.widgetForAction(toolBar.actions().get(0)).setObjectName("AwayButton");
        toolBar.addAction("Mute Microphone").setCheckable(true);
        toolBar.addAction("Mute Speakers");
        toolBar.widgetForAction(toolBar.actions().get(2)).setObjectName("SpeakerMuteButton");
        QSplitter view = new QSplitter(Qt.Orientation.Horizontal);
        view.setProperty("scHandlerID", PreviewWorld.SERVER);
        tree = new QListWidget();
        tree.setObjectName("ServerTreeView");
        QWidget area = new QWidget();
        QVBoxLayout areaLayout = new QVBoxLayout(area);
        areaLayout.setContentsMargins(0, 0, 0, 0);
        QTextBrowser info = new QTextBrowser();
        info.setObjectName("InfoFrame");
        info.setHtml("<b>Preview server</b><br>TeamSpeak shows avatars and details here.");
        areaLayout.addWidget(info);
        view.addWidget(tree);
        view.addWidget(area);
        view.setSizes(List.of(420, 320));
        QTabWidget tabs = new QTabWidget();
        tabs.setObjectName("ServerViewManager");
        tabs.addTab(view, "Preview server");

        QWidget chat = new QWidget();
        QVBoxLayout chatLayout = new QVBoxLayout(chat);
        chatLayout.setContentsMargins(0, 0, 0, 0);
        QTabWidget chats = new QTabWidget();
        chats.setObjectName("ChatTabWidget");
        chats.setTabPosition(QTabWidget.TabPosition.South);
        chats.addTab(chatTab(3, 0, ""), "Preview server");
        chatView = chatTab(2, 1, "");
        chats.addTab(chatView, "Lobby");
        int other = Integer.getInteger("preview.other", 3);
        chats.addTab(chatTab(1, other, "preview-" + other + "="), world.name(other));
        chats.setCurrentIndex(1);
        QTextEdit line = new QTextEdit();
        line.setObjectName("ChatLineEdit");
        line.setPlaceholderText("Try a chat command, e.g. !dice");
        line.setFixedHeight(28);
        line.installEventFilter(new QObject(line) {
            @Override
            public boolean eventFilter(QObject watched, QEvent event) {
                if (event instanceof QKeyEvent key && event.type() == QEvent.Type.KeyPress && key.key() == Qt.Key.Key_Return.value()) {
                    String text = line.toPlainText();
                    line.clear();
                    if (!text.isBlank()) {
                        say(text);
                    }
                    return true;
                }
                return false;
            }
        });
        chatLayout.addWidget(chats);
        chatLayout.addWidget(line);
        QSplitter main = new QSplitter(Qt.Orientation.Vertical);
        main.addWidget(tabs);
        main.addWidget(chat);
        main.setSizes(List.of(460, 140));
        window.setCentralWidget(main);
        window.statusBar().addWidget(new QLabel("Saved files are loaded again by themselves"));
        window.resize(760, 640);
        showTree();
        window.show();
    }

    private static QTextBrowser chatTab(int mode, int target, String person) {
        QTextBrowser t = new QTextBrowser();
        t.setProperty("scHandlerID", PreviewWorld.SERVER);
        t.setProperty("mode", mode);
        t.setProperty("targetID", target);
        t.setProperty("uniqueID", person);
        return t;
    }

    private void say(String text) {
        chat("[b]You:[/b] " + text);
        bus.post(new TextMessageEvent(PreviewWorld.SERVER, TextMessageTargetMode.CHANNEL.value(), 0, PreviewWorld.ME,
                world.name(PreviewWorld.ME), "preview-" + PreviewWorld.ME + "=", text, 0));
    }

    private void showTree() {
        QtThread.post(tree, () -> {
            tree.clear();
            world.tree().forEach(tree::addItem);
        });
    }

    /** Any thread. BBCode as far as the client's chat is commonly used. */
    private void chat(String message) {
        String html = message.replace("&", "&amp;").replace("<", "&lt;").replace("\n", "<br>")
                .replaceAll("(?i)(?<!\\\\)\\[(/?[biu])\\]", "<$1>")
                .replaceAll("(?i)(?<!\\\\)\\[color=([#\\w]+)\\]", "<font color=\"$1\">")
                .replaceAll("(?i)(?<!\\\\)\\[/color\\]", "</font>")
                .replace("\\[", "[");
        QtThread.post(chatView, () -> chatView.append(html));
    }

    /** Loads the files, and again whenever they change. */
    private void watch() {
        while (true) {
            files.forEach((file, loaded) -> {
                try {
                    long changed = Files.getLastModifiedTime(file).toMillis();
                    if (changed != loaded) {
                        files.put(file, changed);
                        String id = modules.install(file);
                        modules.find(id).filter(m -> m.state() == ModuleState.FAILED).ifPresent(m -> problem(file, m.failure().orElse("failed")));
                    }
                } catch (Exception e) {
                    problem(file, e.getMessage());
                }
            });
            try {
                Thread.sleep(400);
            } catch (InterruptedException e) {
                return;
            }
        }
    }

    private void problem(Path file, String text) {
        System.err.println(file.getFileName() + ": " + text);
        chat("[color=red][b]" + file.getFileName() + ":[/b] " + text.replace("[", "\\[") + "[/color]");
    }

    /** Scripts are loaded from {@code lib/js} next to the modules folder. */
    private static void copyScriptLayer(Path base) throws Exception {
        Path to = Files.createDirectories(base.resolve("lib").resolve("js"));
        for (String entry : System.getProperty("java.class.path").split(File.pathSeparator)) {
            Path jar = Path.of(entry);
            String name = String.valueOf(jar.getFileName());
            if (name.equals("ts3jbridge-js.jar") || name.equals("rhino.jar")) {
                Files.copy(jar, to.resolve(name), StandardCopyOption.REPLACE_EXISTING);
            }
        }
    }
}
