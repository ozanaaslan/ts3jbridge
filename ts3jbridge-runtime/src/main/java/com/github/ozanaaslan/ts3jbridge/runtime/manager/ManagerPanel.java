package com.github.ozanaaslan.ts3jbridge.runtime.manager;

import com.github.ozanaaslan.ts3jbridge.api.module.ModuleDescriptor;
import com.github.ozanaaslan.ts3jbridge.api.module.ModuleInfo;
import com.github.ozanaaslan.ts3jbridge.api.module.ModuleState;
import com.github.ozanaaslan.ts3jbridge.runtime.BridgeRuntime;
import com.github.ozanaaslan.ts3jbridge.runtime.module.ModuleManager;
import com.github.ozanaaslan.ts3jbridge.runtime.module.ModuleTrust;
import com.github.ozanaaslan.ts3jbridge.runtime.module.ModuleUpdates;
import com.github.ozanaaslan.ts3jbridge.runtime.module.ModuleUsage;
import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.Component;
import java.awt.Desktop;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.Font;
import java.awt.datatransfer.DataFlavor;
import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import javax.swing.BorderFactory;
import javax.swing.JButton;
import javax.swing.JEditorPane;
import javax.swing.JFileChooser;
import javax.swing.JLabel;
import javax.swing.JOptionPane;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.JSplitPane;
import javax.swing.JTabbedPane;
import javax.swing.JTable;
import javax.swing.JTextArea;
import javax.swing.ListSelectionModel;
import javax.swing.SwingUtilities;
import javax.swing.Timer;
import javax.swing.TransferHandler;
import javax.swing.filechooser.FileNameExtensionFilter;
import javax.swing.table.AbstractTableModel;
import javax.swing.table.DefaultTableCellRenderer;

/** The module manager: lists modules and starts, stops, reloads, installs and removes them. */
public final class ManagerPanel extends JPanel {

    private static final String[] COLUMNS = {"State", "Name", "ID", "Version", "Authors"};

    private final BridgeRuntime runtime;
    private final ModuleManager modules;
    private final ModuleTableModel model = new ModuleTableModel();
    private final JTable table = new JTable(model);
    private final java.util.Map<java.nio.file.Path, ModuleTrust.Report> trusted = new java.util.concurrent.ConcurrentHashMap<>();
    private final JEditorPane details = new JEditorPane("text/html", "");
    private final JTextArea log = new JTextArea();
    private final javax.swing.JCheckBox detailed = new javax.swing.JCheckBox("Detailed log");
    private final JTabbedPane tabs = new JTabbedPane();
    private final JLabel status = new JLabel(" ");
    private final SettingsPage settings = new SettingsPage(this::setStatus);
    private final JButton enableButton = new JButton("Disable");
    private final JButton reloadButton = new JButton("Reload");
    private final JButton removeButton = new JButton("Remove…");
    private final Runnable changed = () -> SwingUtilities.invokeLater(this::refresh);
    private final Timer logTimer;
    private int busy;

    private String usageOf; // the module the next three belong to
    private ModuleUsage lastUsage;
    private Double load;
    private long[] disk;
    private volatile long paintRequestedAt; // nanoTime of an open request whose first paint is to be logged
    private volatile com.github.ozanaaslan.ts3jbridge.api.log.Logger paintLogger;

    /** Logs how long after {@code requestedAt} (nanoTime) the next paint happens, i.e. when the window shows up. */
    public void measureNextPaint(long requestedAt, com.github.ozanaaslan.ts3jbridge.api.log.Logger logger) {
        paintLogger = logger;
        paintRequestedAt = requestedAt;
    }

    @Override
    public void paint(java.awt.Graphics g) {
        super.paint(g);
        long requested = paintRequestedAt;
        if (requested != 0) {
            paintRequestedAt = 0;
            paintLogger.info("Module manager painted {} ms after it was requested", (System.nanoTime() - requested) / 1_000_000);
        }
    }

    public ManagerPanel(BridgeRuntime runtime) {
        super(new BorderLayout(0, 0));
        this.runtime = runtime;
        this.modules = runtime.modules();
        setPreferredSize(new Dimension(960, 620));

        JPanel modulesPage = new JPanel(new BorderLayout(0, 0));
        modulesPage.add(toolBar(), BorderLayout.NORTH);

        table.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
        table.setRowHeight(table.getRowHeight() + 6);
        table.setFillsViewportHeight(true);
        table.setAutoCreateRowSorter(true);
        table.getColumnModel().getColumn(0).setCellRenderer(new StateRenderer());
        table.getColumnModel().getColumn(0).setPreferredWidth(90);
        table.getColumnModel().getColumn(1).setPreferredWidth(200);
        table.getSelectionModel().addListSelectionListener(e -> {
            if (!e.getValueIsAdjusting()) {
                showSelected();
            }
        });

        details.setEditable(false);
        details.putClientProperty(JEditorPane.HONOR_DISPLAY_PROPERTIES, Boolean.TRUE);
        details.setFont(table.getFont());
        log.setEditable(false);
        log.setFont(new Font(Font.MONOSPACED, Font.PLAIN, table.getFont().getSize()));

        JPanel detailPanel = new JPanel(new BorderLayout());
        detailPanel.add(new JScrollPane(details), BorderLayout.CENTER);
        JPanel moduleButtons = new JPanel(new FlowLayout(FlowLayout.LEFT));
        enableButton.addActionListener(e -> toggleSelected());
        reloadButton.addActionListener(e -> selected().ifPresent(m -> op("Reloading " + id(m), () -> modules.reload(id(m)))));
        removeButton.addActionListener(e -> removeSelected());
        moduleButtons.add(enableButton);
        moduleButtons.add(reloadButton);
        moduleButtons.add(removeButton);
        detailPanel.add(moduleButtons, BorderLayout.SOUTH);

        tabs.addTab("Details", detailPanel);
        JPanel logPanel = new JPanel(new BorderLayout());
        logPanel.add(new JScrollPane(log), BorderLayout.CENTER);
        detailed.setToolTipText("Also keeps the small steps of this module, to find out what goes wrong. Counts at once and after a restart");
        detailed.addActionListener(e -> selected().ifPresent(m -> {
            runtime.log().setDetailed(id(m), detailed.isSelected());
            refreshLog();
        }));
        JPanel logOptions = new JPanel(new FlowLayout(FlowLayout.LEFT));
        logOptions.add(detailed);
        logPanel.add(logOptions, BorderLayout.SOUTH);
        tabs.addTab("Log", logPanel);
        tabs.addTab("Settings", settings);
        tabs.addChangeListener(e -> refreshLog());

        JSplitPane split = new JSplitPane(JSplitPane.VERTICAL_SPLIT, new JScrollPane(table), tabs);
        split.setResizeWeight(0.5);
        split.setBorder(null);
        modulesPage.add(split, BorderLayout.CENTER);

        status.setBorder(BorderFactory.createEmptyBorder(3, 8, 3, 8));
        modulesPage.add(status, BorderLayout.SOUTH);

        ObjectExplorer explorer = new ObjectExplorer(runtime.runtimeUi().objects());
        JTabbedPane pages = new JTabbedPane();
        pages.addTab("Modules", modulesPage);
        pages.addTab("Client objects", explorer);
        pages.setToolTipTextAt(1, "The client's live objects: signals, slots and properties modules can use");
        pages.addChangeListener(e -> {
            if (pages.getSelectedComponent() == explorer) {
                explorer.shown();
            }
        });
        add(pages, BorderLayout.CENTER);

        registerKeyboardAction(e -> runtime.refreshManager(), javax.swing.KeyStroke.getKeyStroke("F5"), WHEN_ANCESTOR_OF_FOCUSED_COMPONENT);
        setTransferHandler(new JarDropHandler());
        table.setTransferHandler(getTransferHandler());

        modules.addChangeListener(changed);
        logTimer = new Timer(2000, e -> {
            if (isShowing()) {
                refreshUsage();
                refreshLog(); // only does something while its tab is open
                refreshSettings();
            }
        });
        logTimer.start();
        refresh();
        if (model.getRowCount() > 0) {
            table.setRowSelectionInterval(0, 0);
        }
    }

    /** Another panel takes over. */
    public void close() {
        logTimer.stop();
        modules.removeChangeListener(changed);
    }

    private JPanel toolBar() {
        JPanel bar = new JPanel(new FlowLayout(FlowLayout.LEFT, 6, 6));
        JButton install = new JButton("Install module…");
        install.addActionListener(e -> chooseAndInstall());
        JButton scan = new JButton("Scan folder");
        scan.setToolTipText("Start jars that were copied into the modules folder");
        scan.addActionListener(e -> op("Scanning modules folder", () -> {
            List<String> added = modules.scanForNew();
            setStatusLater(added.isEmpty() ? "No new modules found" : "Added: " + String.join(", ", added));
        }));
        JButton reloadAll = new JButton("Reload all");
        reloadAll.addActionListener(e -> op("Reloading all modules", modules::reloadAll));
        JButton folder = new JButton("Open folder");
        folder.addActionListener(e -> openFolder(modules.modulesDir()));
        bar.add(install);
        bar.add(scan);
        bar.add(reloadAll);
        bar.add(folder);
        JButton updates = new JButton("Check for updates");
        updates.setToolTipText("Asks the addresses that the authors of your modules named. Only files with the key of the installed version are accepted");
        updates.addActionListener(e -> lookForUpdates(updates));
        bar.add(updates);
        JButton refresh = new JButton("Refresh");
        refresh.setToolTipText("Build this window anew if it is not shown properly (F5). Also in the menu Plugins, in case the window stays empty");
        refresh.addActionListener(e -> runtime.refreshManager());
        bar.add(refresh);
        bar.add(new JLabel("   Drop .jar or .js files here to install them."));
        return bar;
    }

    // ---- actions -----------------------------------------------------------

    /** Called when the look changes (it follows TeamSpeak's skin): re-render the state colours. */
    @Override
    public void updateUI() {
        super.updateUI();
        if (details != null) {
            javax.swing.SwingUtilities.invokeLater(this::showSelected);
        }
    }

    private void toggleSelected() {
        selected().ifPresent(m -> {
            String id = id(m);
            if (m.state() == ModuleState.ENABLED) {
                op("Disabling " + id, () -> modules.disable(id));
            } else {
                op("Enabling " + id, () -> modules.enable(id));
            }
        });
    }

    private void removeSelected() {
        selected().ifPresent(m -> {
            int answer = JOptionPane.showConfirmDialog(this,
                    "Stop " + m.descriptor().name() + " and delete " + m.file().getFileName() + "?\nThis cannot be undone.",
                    "Remove module", JOptionPane.OK_CANCEL_OPTION, JOptionPane.WARNING_MESSAGE);
            if (answer == JOptionPane.OK_OPTION) {
                op("Removing " + id(m), () -> {
                    try {
                        modules.remove(id(m));
                    } catch (IOException ex) {
                        throw new IllegalStateException("Could not delete " + m.file() + ": " + ex.getMessage(), ex);
                    }
                });
            }
        });
    }

    private void chooseAndInstall() {
        JFileChooser chooser = new JFileChooser();
        chooser.setDialogTitle("Install ts3jbridge module");
        chooser.setFileFilter(new FileNameExtensionFilter("ts3jbridge modules (*.jar, *.js)", "jar", "js"));
        chooser.setMultiSelectionEnabled(true);
        if (chooser.showOpenDialog(this) == JFileChooser.APPROVE_OPTION) {
            install(List.of(chooser.getSelectedFiles()));
        }
    }

    private void lookForUpdates(JButton button) {
        List<ModuleInfo> asked = modules.all().stream().filter(ModuleUpdates::offered).toList();
        button.setEnabled(false);
        setStatus("Asking for updates of ts3jbridge and " + asked.size() + " module(s)…");
        Thread.ofVirtual().start(() -> {
            ModuleUpdates updates = new ModuleUpdates(modules);
            List<ModuleUpdates.Update> found = new ArrayList<>();
            List<String> failed = new ArrayList<>();
            String plugin = null;
            try {
                plugin = "dev".equals(runtime.runtimeVersion()) ? null
                        : ModuleUpdates.plugin(runtime.runtimeVersion(), java.net.URI.create(ModuleUpdates.PLUGIN)).orElse(null);
            } catch (IOException | RuntimeException ex) {
                failed.add("ts3jbridge (" + reason(ex) + ")");
            }
            String newPlugin = plugin;
            for (ModuleInfo m : asked) {
                try {
                    updates.check(m).ifPresent(found::add);
                } catch (IOException | RuntimeException ex) {
                    failed.add(m.descriptor().name() + " (" + reason(ex) + ")");
                }
            }
            SwingUtilities.invokeLater(() -> {
                button.setEnabled(true);
                String problems = failed.isEmpty() ? "" : ". Not possible: " + String.join(", ", failed);
                setStatus((newPlugin != null ? "ts3jbridge " + newPlugin + " is there. " : "")
                        + (found.isEmpty() ? newPlugin != null ? "No updates of modules" : "No updates" : found.size() + " update(s) of modules") + problems);
                if (newPlugin != null && JOptionPane.showConfirmDialog(this, "<html><body style='width:360px'><b>ts3jbridge " + esc(newPlugin) + "</b> is there, you have "
                        + esc(runtime.runtimeVersion()) + ".<br><br>Open the page with the download? Close TeamSpeak before you install it. Your modules and settings stay.</body></html>",
                        "A new version of ts3jbridge", JOptionPane.OK_CANCEL_OPTION, JOptionPane.PLAIN_MESSAGE) == JOptionPane.OK_OPTION) {
                    try {
                        Desktop.getDesktop().browse(java.net.URI.create(ModuleUpdates.PLUGIN));
                    } catch (IOException | RuntimeException ex) {
                        setStatus("The download is at " + ModuleUpdates.PLUGIN);
                    }
                }
                if (!found.isEmpty() && wants(found)) {
                    op("Updating " + found.size() + " module(s)", () -> {
                        List<String> bad = new ArrayList<>();
                        for (ModuleUpdates.Update u : found) {
                            try {
                                updates.install(u);
                            } catch (IOException | RuntimeException ex) {
                                bad.add(u.name() + " (" + reason(ex) + ")");
                            }
                        }
                        setStatusLater((found.size() - bad.size()) + " updated" + (bad.isEmpty() ? "" : ". Not updated: " + String.join(", ", bad)));
                    });
                }
            });
        });
    }

    private static String reason(Exception ex) {
        return ex.getMessage() == null ? ex.getClass().getSimpleName() : ex.getMessage();
    }

    private boolean wants(List<ModuleUpdates.Update> found) {
        StringBuilder sb = new StringBuilder("<html><body style='width:360px'>");
        for (ModuleUpdates.Update u : found) {
            sb.append("<p><b>").append(esc(u.name())).append("</b> ").append(esc(u.from())).append(" → ").append(esc(u.to())).append(", from ").append(esc(u.file().getHost()));
            if (!u.notes().isBlank()) {
                sb.append("<br>").append(esc(u.notes()).replace("\n", "<br>"));
            }
            sb.append("</p><br>");
        }
        return JOptionPane.showConfirmDialog(this, sb + "</body></html>", "Install updates?", JOptionPane.OK_CANCEL_OPTION, JOptionPane.PLAIN_MESSAGE) == JOptionPane.OK_OPTION;
    }

    private void install(List<File> files) {
        List<File> jars = files.stream().filter(f -> ModuleManager.isModuleFile(f.toPath())).toList();
        if (jars.isEmpty()) {
            setStatus("Only .jar and .js files can be installed");
            return;
        }
        op("Installing " + jars.size() + " module(s)", () -> {
            List<String> done = new ArrayList<>();
            List<String> failed = new ArrayList<>();
            for (File f : jars) {
                try {
                    done.add(modules.install(f.toPath()));
                } catch (Exception ex) {
                    failed.add(f.getName() + " (" + ex.getMessage() + ")");
                }
            }
            setStatusLater((done.isEmpty() ? "" : "Installed: " + String.join(", ", done) + ". ")
                    + (failed.isEmpty() ? "" : "Not installed: " + String.join(", ", failed)));
        });
    }

    /** Runs a module operation on the runtime's module thread and refreshes afterwards. */
    private void op(String what, Runnable action) {
        busy++;
        setStatus(what + "…");
        updateButtons();
        runtime.runModuleOp(what, () -> {
            String result = null;
            try {
                action.run();
            } catch (RuntimeException ex) {
                result = what + " failed: " + ex.getMessage();
                throw ex;
            } finally {
                String message = result;
                SwingUtilities.invokeLater(() -> {
                    busy--;
                    if (message != null) {
                        setStatus(message);
                    } else if (status.getText().endsWith("…")) {
                        setStatus(what + ": done");
                    }
                    refresh();
                });
            }
        });
    }

    private static void openFolder(Path dir) {
        try {
            Desktop.getDesktop().open(dir.toFile());
        } catch (IOException | UnsupportedOperationException ex) {
            JOptionPane.showMessageDialog(null, dir.toString(), "Modules folder", JOptionPane.INFORMATION_MESSAGE);
        }
    }

    // ---- view --------------------------------------------------------------

    private void refresh() {
        String selectedId = selected().map(ManagerPanel::id).orElse(null);
        model.set(modules.all());
        if (selectedId != null) {
            for (int row = 0; row < model.getRowCount(); row++) {
                int viewRow = table.convertRowIndexToView(row);
                if (id(model.rows.get(row)).equals(selectedId) && viewRow >= 0) {
                    table.setRowSelectionInterval(viewRow, viewRow);
                    break;
                }
            }
        }
        showSelected();
        long enabled = model.rows.stream().filter(m -> m.state() == ModuleState.ENABLED).count();
        if (busy == 0 && (status.getText().isBlank() || status.getText().startsWith("Modules:"))) {
            setStatus("Modules: " + enabled + " enabled / " + model.rows.size() + " installed  ·  " + modules.modulesDir());
        }
    }

    /** Keeps the numbers in the details current, without moving what somebody is reading or selecting. */
    private void refreshUsage() {
        Optional<ModuleInfo> sel = selected();
        if (tabs.getSelectedIndex() != 0 || sel.isEmpty() || sel.get().state() != ModuleState.ENABLED
                || details.getSelectionStart() != details.getSelectionEnd()) {
            return;
        }
        java.awt.Rectangle seen = details.getVisibleRect();
        details.setText(describe(sel.get()));
        SwingUtilities.invokeLater(() -> details.scrollRectToVisible(seen));
    }

    private void showSelected() {
        Optional<ModuleInfo> sel = selected();
        if (sel.isEmpty()) {
            details.setText("<html><body style='padding:8px'><i>No module selected.</i></body></html>");
        } else {
            details.setText(describe(sel.get()));
            details.setCaretPosition(0);
        }
        refreshLog();
        refreshSettings();
        updateButtons();
    }

    private void refreshSettings() {
        Optional<com.github.ozanaaslan.ts3jbridge.runtime.module.SettingsImpl> page = selected().flatMap(m -> modules.settings(id(m)));
        int tab = tabs.indexOfComponent(settings);
        tabs.setEnabledAt(tab, page.isPresent());
        tabs.setToolTipTextAt(tab, page.isPresent() ? null : "This module has no settings, or it is not running");
        if (page.isEmpty() && tabs.getSelectedIndex() == tab) {
            tabs.setSelectedIndex(0);
        }
        settings.show(page.orElse(null));
    }

    private void updateButtons() {
        Optional<ModuleInfo> sel = selected();
        boolean has = sel.isPresent() && busy == 0;
        enableButton.setEnabled(has);
        reloadButton.setEnabled(has && sel.get().state() == ModuleState.ENABLED);
        removeButton.setEnabled(has);
        enableButton.setText(sel.isPresent() && sel.get().state() == ModuleState.ENABLED ? "Disable" : "Enable");
    }

    private void trust(StringBuilder sb, ModuleInfo m) {
        ModuleTrust.Report r = trusted.get(m.file());
        Thread.ofVirtual().start(() -> modules.trust(m).filter(now -> !now.equals(trusted.put(m.file(), now)))
                .ifPresent(now -> SwingUtilities.invokeLater(() -> {
                    if (selected().filter(s -> s.file().equals(m.file())).isPresent()) {
                        details.setText(describe(m));
                        details.setCaretPosition(0);
                    }
                })));
        if (r == null) {
            row(sb, "Checksum", "…");
            return;
        }
        row(sb, "SHA-256", r.sha256() + (r.changed().isEmpty() ? "" : " (new file since " + r.changed() + ")"));
        String by = "\"" + r.signer() + "\", key " + (r.key().isEmpty() ? "" : r.key().substring(0, 16));
        row(sb, "Signature", switch (r.signature()) {
            case NONE -> "Not signed. Compare the checksum with the one of its author.";
            case SIGNED -> "Signed by " + by + ". Compare the key once; another key is noticed later.";
            case OTHER_KEY -> "WARNING: " + (r.key().isEmpty() ? "not signed any more" : "signed by " + by + ", not by the key of the version before") + ". Ask its author. If it is right, remove the module and install it again.";
            case BROKEN -> "WARNING: this file was changed after it was signed. Do not use it.";
        });
    }

    private String describe(ModuleInfo m) {
        ModuleDescriptor d = m.descriptor();
        StringBuilder sb = new StringBuilder("<html><body style='padding:8px'>");
        sb.append("<b style='font-size:larger'>").append(esc(d.name())).append("</b> ").append(esc(d.version()));
        sb.append(" &nbsp;<span style='color:").append(hex(stateColor(m.state()))).append("'>")
                .append(label(m)).append("</span><br>");
        if (!d.description().isBlank()) {
            sb.append("<p>").append(esc(d.description())).append("</p>");
        }
        m.failure().ifPresent(f -> sb.append("<p style='color:" + hex(stateColor(ModuleState.FAILED)) + "'><b>Problem:</b> ").append(esc(f)).append("</p>"));
        sb.append("<table cellpadding='2'>");
        row(sb, "ID", d.id());
        row(sb, "Authors", d.authors().isEmpty() ? "-" : String.join(", ", d.authors()));
        row(sb, "File", m.file().toString());
        trust(sb, m);
        row(sb, "Main class", d.mainClass());
        row(sb, "Requires", deps(d.depends()));
        row(sb, "Optional", deps(d.softDepends()));
        if (m.state() == ModuleState.ENABLED) {
            modules.usage(d.id()).ifPresent(u -> usage(sb, m, u));
        }
        sb.append("</table></body></html>");
        return sb.toString();
    }

    private void usage(StringBuilder sb, ModuleInfo m, ModuleUsage now) {
        String id = id(m);
        boolean same = id.equals(usageOf) && lastUsage != null && now.runningNanos() >= lastUsage.runningNanos();
        if (!same) {
            usageOf = id;
            load = null;
            lastUsage = now;
            disk = null;
            runtime.runInBackground(() -> {
                long[] size = modules.diskUse(m);
                SwingUtilities.invokeLater(() -> {
                    if (id.equals(usageOf)) {
                        disk = size;
                    }
                });
            });
        } else if (now.takenAt() - lastUsage.takenAt() > 1_000_000_000L) {
            load = now.loadSince(lastUsage);
            lastUsage = now;
        }
        sb.append("<tr><td colspan='2'><br><b>Usage</b></td></tr>");
        row(sb, "Processor", load == null ? "measuring…" : UsageText.percent(load) + " of one core");
        row(sb, "Events", UsageText.calls(now.events(), "events") + ", " + modules.handlerCount(id) + " handlers");
        if (now.sound().calls() > 0) {
            row(sb, "Sound", UsageText.calls(now.sound(), "blocks"));
        }
        row(sb, "Threads", now.threads() == 0 ? "none" : now.threads() + ", " + UsageText.duration(now.threadNanos()) + " of processor time");
        row(sb, "Errors", now.failures() == 0 ? "none" : now.failures() + " events failed, see the tab Log");
        row(sb, "Running for", UsageText.duration(now.runningNanos()) + ", started in " + now.startMillis() + " ms");
        row(sb, "On disk", disk == null ? "…" : UsageText.size(disk[0]) + " module, " + UsageText.size(disk[1]) + " data");
        sb.append("<tr><td></td><td style='color:gray'>TeamSpeak waits for events and sound, so these should be short. "
                + "Memory and drawing windows are shared by all modules and not included.</td></tr>");
    }

    private String deps(List<String> ids) {
        if (ids.isEmpty()) {
            return "-";
        }
        List<String> parts = new ArrayList<>();
        for (String id : ids) {
            String state = modules.find(id).map(i -> i.state().name().toLowerCase(Locale.ROOT)).orElse("not installed");
            parts.add(id + " (" + state + ")");
        }
        return String.join(", ", parts);
    }

    private static void row(StringBuilder sb, String key, String value) {
        sb.append("<tr><td style='color:gray'>").append(key).append("</td><td>").append(esc(value)).append("</td></tr>");
    }

    private void refreshLog() {
        if (tabs.getSelectedIndex() != 1) {
            return;
        }
        String id = selected().map(ManagerPanel::id).orElse(null);
        detailed.setEnabled(id != null);
        detailed.setSelected(id != null && runtime.log().isDetailed(id));
        Path file = runtime.logsDir().resolve("latest.log");
        StringBuilder sb = new StringBuilder();
        try {
            List<String> lines = Files.readAllLines(file, StandardCharsets.UTF_8);
            String tag = id == null ? null : "[" + id + "]";
            boolean inEntry = false;
            List<String> picked = new ArrayList<>();
            for (String line : lines) {
                boolean header = line.length() > 24 && Character.isDigit(line.charAt(0));
                if (header) {
                    inEntry = tag == null || line.contains(tag);
                }
                if (inEntry) {
                    picked.add(line);
                }
            }
            for (String line : picked.subList(Math.max(0, picked.size() - 400), picked.size())) {
                sb.append(line).append('\n');
            }
        } catch (IOException ex) {
            sb.append("Cannot read ").append(file).append(": ").append(ex.getMessage());
        }
        if (!sb.toString().equals(log.getText())) {
            log.setText(sb.toString());
            log.setCaretPosition(log.getDocument().getLength());
        }
    }

    private Optional<ModuleInfo> selected() {
        int viewRow = table.getSelectedRow();
        if (viewRow < 0) {
            return Optional.empty();
        }
        int row = table.convertRowIndexToModel(viewRow);
        return row < model.rows.size() ? Optional.of(model.rows.get(row)) : Optional.empty();
    }

    private void setStatus(String text) {
        status.setText(text);
    }

    private void setStatusLater(String text) {
        SwingUtilities.invokeLater(() -> setStatus(text));
    }

    private String label(ModuleInfo m) {
        if (m.state() == ModuleState.DISABLED && !modules.isDisabled(id(m))) {
            return "Stopped";
        }
        return switch (m.state()) {
            case ENABLED -> "Enabled";
            case DISABLED -> "Disabled";
            case FAILED -> "Failed";
            case LOADED -> "Loaded";
            case DISCOVERED -> "Found";
        };
    }

    private static Color stateColor(ModuleState state) {
        return switch (state) {
            case ENABLED -> new Color(darkTheme() ? 0x81c784 : 0x2e7d32);
            case FAILED -> new Color(darkTheme() ? 0xef9a9a : 0xc62828);
            case DISABLED -> Color.GRAY;
            default -> new Color(darkTheme() ? 0xffb74d : 0xef6c00);
        };
    }

    /** Whether the current Swing look (which follows TeamSpeak) has a dark background. */
    private static boolean darkTheme() {
        Color bg = javax.swing.UIManager.getColor("Panel.background");
        return bg != null && (0.2126 * bg.getRed() + 0.7152 * bg.getGreen() + 0.0722 * bg.getBlue()) < 115;
    }

    private static String hex(Color c) {
        return String.format("#%02x%02x%02x", c.getRed(), c.getGreen(), c.getBlue());
    }

    private static String id(ModuleInfo m) {
        return m.descriptor().id();
    }

    private static String esc(String s) {
        return s == null ? "" : s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;");
    }

    // ---- table -------------------------------------------------------------

    private final class ModuleTableModel extends AbstractTableModel {
        final List<ModuleInfo> rows = new ArrayList<>();

        void set(List<ModuleInfo> all) {
            rows.clear();
            rows.addAll(all);
            fireTableDataChanged();
        }

        @Override
        public int getRowCount() {
            return rows.size();
        }

        @Override
        public int getColumnCount() {
            return COLUMNS.length;
        }

        @Override
        public String getColumnName(int column) {
            return COLUMNS[column];
        }

        @Override
        public Object getValueAt(int row, int column) {
            ModuleInfo m = rows.get(row);
            ModuleDescriptor d = m.descriptor();
            return switch (column) {
                case 0 -> m;
                case 1 -> d.name();
                case 2 -> d.id();
                case 3 -> d.version();
                default -> String.join(", ", d.authors());
            };
        }
    }

    private final class StateRenderer extends DefaultTableCellRenderer {
        @Override
        public Component getTableCellRendererComponent(JTable t, Object value, boolean selected, boolean focus, int row, int column) {
            ModuleInfo m = (ModuleInfo) value;
            super.getTableCellRendererComponent(t, "● " + label(m), selected, focus, row, column);
            if (!selected) {
                setForeground(stateColor(m.state()));
            }
            return this;
        }
    }

    private final class JarDropHandler extends TransferHandler {
        @Override
        public boolean canImport(TransferSupport support) {
            return support.isDataFlavorSupported(DataFlavor.javaFileListFlavor);
        }

        @Override
        @SuppressWarnings("unchecked")
        public boolean importData(TransferSupport support) {
            try {
                install((List<File>) support.getTransferable().getTransferData(DataFlavor.javaFileListFlavor));
                return true;
            } catch (Exception ex) {
                setStatus("Drop failed: " + ex.getMessage());
                return false;
            }
        }
    }
}
