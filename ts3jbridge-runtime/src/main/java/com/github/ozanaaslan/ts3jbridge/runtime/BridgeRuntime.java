package com.github.ozanaaslan.ts3jbridge.runtime;

import com.github.ozanaaslan.ts3jbridge.api.log.Logger;
import com.github.ozanaaslan.ts3jbridge.runtime.command.CommandDispatcher;
import com.github.ozanaaslan.ts3jbridge.runtime.event.EventBusImpl;
import com.github.ozanaaslan.ts3jbridge.runtime.hook.ClientSurvey;
import com.github.ozanaaslan.ts3jbridge.runtime.hook.HookRegistry;
import com.github.ozanaaslan.ts3jbridge.runtime.internal.NativeCallbacks;
import com.github.ozanaaslan.ts3jbridge.runtime.internal.TeamSpeakImpl;
import com.github.ozanaaslan.ts3jbridge.runtime.log.RuntimeLog;
import com.github.ozanaaslan.ts3jbridge.api.event.sdk.MenuItemEvent;
import com.github.ozanaaslan.ts3jbridge.api.sdk.PluginMenuType;
import com.github.ozanaaslan.ts3jbridge.api.ui.Panel;
import com.github.ozanaaslan.ts3jbridge.api.ui.Ui;
import com.github.ozanaaslan.ts3jbridge.runtime.manager.ManagerPanel;
import com.github.ozanaaslan.ts3jbridge.runtime.module.ModuleManager;
import com.github.ozanaaslan.ts3jbridge.runtime.ui.QtLayer;
import com.github.ozanaaslan.ts3jbridge.runtime.ui.UiProvider;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;

/** Wires the runtime services together. One instance per plugin start. */
public final class BridgeRuntime {

    private final Path baseDir;
    private final Path modulesDir;
    private final Path configDir;
    private final Path logsDir;
    private final String platform;
    private final String nativeVersion;
    private final Instant startedAt = Instant.now();

    private final RuntimeLog log;
    private final Logger logger;
    private final TeamSpeakImpl teamSpeak;
    private final EventBusImpl eventBus;
    private final ModuleManager modules;
    private final CommandDispatcher commands;
    private final UiProvider ui;
    private final Ui runtimeUi;
    private final HookRegistry hooks;
    private final com.github.ozanaaslan.ts3jbridge.runtime.audio.AudioRegistry audio;
    private final com.github.ozanaaslan.ts3jbridge.runtime.widget.WidgetRegistry widgets;
    private final ClientSurvey survey;
    private final ExecutorService moduleOps = Executors.newSingleThreadExecutor(r -> {
        Thread t = new Thread(r, "ts3jbridge-modules");
        t.setDaemon(true);
        return t;
    });
    private volatile Panel managerWindow;
    private static final String MANAGER_TITLE = "ts3jbridge Module Manager";
    private volatile ManagerPanel managerPanel;
    private volatile long managerRequestedAt;

    /** Menu item IDs of ts3plugin_initMenus (native/src/plugin.cpp). */
    private static final int MENU_MODULE_MANAGER = 1;
    private static final int MENU_RELOAD_ALL = 2;
    private static final int MENU_REFRESH_MANAGER = 3;

    BridgeRuntime(Path baseDir, String platform, String nativeVersion) throws IOException {
        this.baseDir = baseDir.toAbsolutePath();
        this.modulesDir = this.baseDir.resolve("modules");
        this.configDir = this.baseDir.resolve("config");
        this.logsDir = this.baseDir.resolve("logs");
        this.platform = platform;
        this.nativeVersion = nativeVersion;
        String earlier = EarlierPlugin.takeOver(this.baseDir);
        Files.createDirectories(modulesDir);
        Files.createDirectories(configDir);
        Files.createDirectories(logsDir);

        this.log = new RuntimeLog(logsDir, Boolean.getBoolean("ts3jbridge.debug"));
        this.logger = log.logger("ts3jbridge");
        if (earlier != null) {
            logger.info("{}", earlier);
        }
        this.teamSpeak = new TeamSpeakImpl();
        this.eventBus = new EventBusImpl();
        this.ui = QtLayer.load(this.baseDir, logger);
        this.runtimeUi = ui.forOwner("ts3jbridge", logger);
        this.hooks = new HookRegistry(teamSpeak, eventBus.view("ts3jbridge", logger));
        teamSpeak.connect(eventBus.view("ts3jbridge", logger), hooks::pluginId, logger);
        this.audio = new com.github.ozanaaslan.ts3jbridge.runtime.audio.AudioRegistry(teamSpeak, eventBus.view("ts3jbridge", logger));
        this.widgets = new com.github.ozanaaslan.ts3jbridge.runtime.widget.WidgetRegistry(teamSpeak, eventBus.view("ts3jbridge", logger),
                configDir.resolve("widgets.properties"), logger);
        ui.showWidgets(widgets);
        ui.serverTabs(() -> teamSpeak.sdk().guiConnect(com.github.ozanaaslan.ts3jbridge.api.sdk.PluginConnectTab.NEW, "", "127.0.0.1:1", "", "Shadow",
                "", "", "", "", "", "", "", "", "")); // nobody answers there
        this.survey = new ClientSurvey(runtimeUi.objects(), logsDir.resolve("client-survey.txt"), logger);
        this.modules = new ModuleManager(modulesDir, configDir, log, eventBus, teamSpeak, new ModuleManager.UiHooks() {
            @Override
            public Ui forModule(String id, Logger moduleLogger) {
                return ui.forOwner(id, moduleLogger);
            }

            @Override
            public com.github.ozanaaslan.ts3jbridge.api.hook.Hooks hooks(String id, Logger moduleLogger) {
                return hooks.forOwner(id, moduleLogger);
            }

            @Override
            public com.github.ozanaaslan.ts3jbridge.api.audio.Audio audio(String id, com.github.ozanaaslan.ts3jbridge.api.event.EventBus events, Logger moduleLogger) {
                return audio.forOwner(id, events, moduleLogger);
            }

            @Override
            public com.github.ozanaaslan.ts3jbridge.api.widget.Widgets widgets(String id, Logger moduleLogger) {
                return widgets.forOwner(id, moduleLogger);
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
                return QtLayer.qtJambiLoader();
            }
        });
        this.commands = new CommandDispatcher(this);
        eventBus.addChangeListener(() -> NativeCallbacks.updateGates(eventBus));
        com.github.ozanaaslan.ts3jbridge.runtime.event.ClientEvents.install(teamSpeak.servers(), eventBus.view("ts3jbridge", logger));
    }

    void start() {
        logger.info("ts3jbridge runtime {} (native {}, {}) on Java {} ({}), {} {} {}", runtimeVersion(), nativeVersion, platform,
                Runtime.version(), System.getProperty("java.vendor"), System.getProperty("os.name"), System.getProperty("os.version"),
                System.getProperty("os.arch"));
        logger.info("Java home: {}", System.getProperty("java.home"));
        fixBundledJrePermissions();
        logger.info("UI: {}", ui.describe());
        com.github.ozanaaslan.ts3jbridge.runtime.ui.SwingTheme.init(logger); // system look now, TeamSpeak's colours once the Qt layer reads them
        eventBus.view("ts3jbridge", logger).subscribe(MenuItemEvent.class, this::onPluginMenu);
        modules.loadAndEnableAll();
        modules.checkFiles();
        runtimeUi.whenReady(() -> logger.info("TeamSpeak UI ready {} ms after the runtime started",
                java.time.Duration.between(startedAt, Instant.now()).toMillis()));
    }

    /** EDT: builds the manager content; {@code requestedAt} (nanoTime, 0 = prepared in advance) is for timing. */
    private ManagerPanel createManagerPanel(long requestedAt) {
        long t0 = System.nanoTime();
        ManagerPanel panel = new ManagerPanel(this);
        ManagerPanel old = managerPanel;
        managerPanel = panel;
        if (old != null) {
            old.close();
        }
        logger.info("Module manager content built in {} ms{}", (System.nanoTime() - t0) / 1_000_000,
                requestedAt == 0 ? " (prepared in advance)" : "");
        if (requestedAt != 0) {
            panel.measureNextPaint(requestedAt, logger);
        }
        return panel;
    }

    void shutdown() {
        hooks.close();
        survey.stop();
        moduleOps.shutdownNow();
        try {
            moduleOps.awaitTermination(3, TimeUnit.SECONDS);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
        try {
            modules.disableAll();
        } catch (Throwable t) {
            logger.error("Error while disabling modules", t);
        }
        try {
            ui.shutdown();
        } catch (Throwable t) {
            logger.error("Error while removing UI elements", t);
        }
        logger.info("Runtime stopped");
        log.close();
    }

    private void onPluginMenu(MenuItemEvent e) {
        if (e.type() != PluginMenuType.GLOBAL) {
            return;
        }
        switch (e.menuItemID()) {
            case MENU_MODULE_MANAGER -> openManager();
            case MENU_RELOAD_ALL -> runModuleOp("Reload all modules", modules::reloadAll);
            case MENU_REFRESH_MANAGER -> refreshManager();
            default -> { }
        }
    }

    /** For what takes a moment and changes nothing, such as looking at the disk. */
    public void runInBackground(Runnable work) {
        java.util.concurrent.CompletableFuture.runAsync(work);
    }

    /** Opens (or brings to front) the module manager window. Any thread. */
    public synchronized void openManager() {
        long requestedAt = System.nanoTime();
        managerRequestedAt = requestedAt;
        Panel window = managerWindow;
        if (window == null) {
            managerWindow = runtimeUi.window(MANAGER_TITLE, 960, 620, () -> createManagerPanel(managerRequestedAt));
        } else {
            ManagerPanel panel = managerPanel;
            if (panel != null) {
                panel.measureNextPaint(requestedAt, logger);
            }
            window.show();
        }
    }

    /** Builds the content of the module manager anew, for when it was not drawn properly. Any thread. */
    public synchronized void refreshManager() {
        Panel window = managerWindow;
        if (window != null) {
            logger.info("Module manager: refresh");
            window.reload();
        }
        openManager();
    }

    /** Runs a module operation off the UI threads, one at a time; failures are logged. */
    public java.util.concurrent.Future<?> runModuleOp(String what, Runnable op) {
        return moduleOps.submit(() -> {
            try {
                op.run();
            } catch (Throwable t) {
                logger.error("{} failed", what, t);
            }
        });
    }

    public HookRegistry hooks() {
        return hooks;
    }

    public ClientSurvey survey() {
        return survey;
    }

    public UiProvider ui() {
        return ui;
    }

    public Path configDir() {
        return configDir;
    }

    public RuntimeLog log() {
        return log;
    }

    public Path logsDir() {
        return logsDir;
    }

    /** Some archive tools drop the executable bit; ProcessBuilder needs it on jspawnhelper. */
    private void fixBundledJrePermissions() {
        if (platform.startsWith("win")) {
            return;
        }
        Path helper = Path.of(System.getProperty("java.home"), "lib", "jspawnhelper");
        if (Files.exists(helper) && !Files.isExecutable(helper) && !helper.toFile().setExecutable(true)) {
            logger.warn("Could not make {} executable; starting processes from modules may fail", helper);
        }
    }

    public String runtimeVersion() {
        String v = BridgeRuntime.class.getPackage().getImplementationVersion();
        return v != null ? v : "dev";
    }

    public Path baseDir() {
        return baseDir;
    }

    public Path modulesDir() {
        return modulesDir;
    }

    public String platform() {
        return platform;
    }

    public String nativeVersion() {
        return nativeVersion;
    }

    public Instant startedAt() {
        return startedAt;
    }

    /** The runtime's own {@link Ui} (owner "ts3jbridge"). */
    public Ui runtimeUi() {
        return runtimeUi;
    }

    public Logger logger() {
        return logger;
    }

    public TeamSpeakImpl teamSpeak() {
        return teamSpeak;
    }

    public EventBusImpl eventBus() {
        return eventBus;
    }

    public ModuleManager modules() {
        return modules;
    }

    public CommandDispatcher commands() {
        return commands;
    }
}
