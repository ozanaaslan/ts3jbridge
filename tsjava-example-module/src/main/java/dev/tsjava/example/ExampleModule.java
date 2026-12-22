package dev.tsjava.example;

import dev.tsjava.api.TeamSpeak;
import dev.tsjava.api.event.Subscribe;
import dev.tsjava.api.client.Channel;
import dev.tsjava.api.client.Client;
import dev.tsjava.api.client.Server;
import dev.tsjava.api.event.client.ClientJoinedEvent;
import dev.tsjava.api.event.client.ClientLeftEvent;
import dev.tsjava.api.event.client.ClientMovedEvent;
import dev.tsjava.api.event.client.MessageReceivedEvent;
import dev.tsjava.api.event.client.PokedEvent;
import dev.tsjava.api.event.client.ServerConnectedEvent;
import dev.tsjava.api.event.sdk.ConnectStatusChangeEvent;
import dev.tsjava.api.event.sdk.CurrentServerConnectionChangedEvent;
import dev.tsjava.api.event.sdk.TextMessageEvent;
import dev.tsjava.api.module.Module;
import dev.tsjava.api.sdk.ClientProperties;
import dev.tsjava.api.sdk.ConnectStatus;
import dev.tsjava.api.sdk.TeamSpeakException;
import dev.tsjava.api.sdk.Ts3Functions;
import dev.tsjava.api.sdk.VirtualServerProperties;
import dev.tsjava.api.ui.DockArea;
import dev.tsjava.api.ui.KnownObjects;
import dev.tsjava.api.ui.Panel;
import dev.tsjava.api.ui.Placement;
import dev.tsjava.api.ui.Section;
import java.awt.BorderLayout;
import java.awt.FlowLayout;
import java.time.LocalTime;
import java.time.format.DateTimeFormatter;
import javax.swing.BorderFactory;
import javax.swing.JButton;
import javax.swing.JComponent;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.JTextArea;
import javax.swing.JTextField;
import javax.swing.SwingUtilities;

/** Example module: events, calls into the TeamSpeak SDK, and the client UI (menu, toolbar, dock, status bar, chat tab). */
public final class ExampleModule extends Module {

    private final JTextArea eventLog = new JTextArea(8, 30);
    private volatile Panel dock;

    @Override
    public void onEnable() {
        logger().info("Hello from {} {}!", descriptor().name(), descriptor().version());
        teamSpeak().printToCurrentTab("[color=green]Example module enabled.[/color] Connect to a server to see events.");

        // 1) Annotated listener object
        events().registerListener(this);

        // 2) Lambda subscription
        events().subscribe(CurrentServerConnectionChangedEvent.class,
                e -> logger().info("Switched to server tab #{}", e.connectionId()));

        // 3) The client UI
        ui().menu("Tools").addAction("Example: say hello", () -> teamSpeak().printToCurrentTab("[b]Hello[/b] from the example module (Tools menu)."));
        ui().addToolBarButton("Java", "Show or hide the example panel", this::toggleDock);
        ui().embed(Section.STATUS_BAR, Placement.AFTER, () -> new JLabel(" Example module active "));
        ui().embed(Section.CHAT_TABS, Placement.TAB, this::chatTab).setTitle("Java");
        ui().embed(Section.CHANNEL_TREE, Placement.AFTER, () -> new JLabel(" Java under the channel tree (one per server tab) "));
        ui().clientAction("Connections", "Disconnect from Current").onTriggered(() -> note("You clicked Disconnect"));
        ui().whenReady(() -> logger().info("TeamSpeak UI ready, Qt layer available: {}", ui().isAvailable()));

        // The client's own extension points: right-click menus, hotkeys, info panel
        hooks().clientMenu("Example: who is this?", c -> show(c.nickname() + " is in " + c.channel().name() + ", client ID " + c.id()));
        hooks().channelMenu("Example: about this channel", c -> show(String.join(" / ", c.path()) + ": " + c.clients().size() + " clients you can see"));
        hooks().hotkey("hello", "Example module: say hello", () -> show("Hello from your hotkey"));
        hooks().clientInfo(c -> "Client ID " + c.id() + (c.isTalking() ? ", talking" : ""));
        hooks().channelInfo(c -> "Path: " + String.join(" / ", c.path()).replace("[", "\\["));
        ui().objects().onObject("QDialog", d -> logger().info("Dialog opened: {} \"{}\"", d.className(), d.objectName()));

        // 4) Client internals beyond the plugin SDK: signals, slots and properties by name
        ui().objects().onSignal(KnownObjects.SERVER_VIEW_MANAGER, KnownObjects.CURRENT_SERVER_VIEW_CHANGED,
                e -> note("Server tab switched (client signal): " + e.arg(0)));
        ui().objects().onSignal(KnownObjects.SERVER_VIEW_MANAGER, KnownObjects.SERVER_STATUS_CHANGED,
                e -> note("Server #" + e.arg(0) + " status " + e.arg(1) + " (client signal)"));
        ui().objects().onSignal(KnownObjects.MAIN_WINDOW, KnownObjects.SERVER_LOG_MESSAGE,
                e -> logger().info("Server log: {}", e.arguments()));
        ui().whenReady(() -> ui().objects().mainWindow()
                .thenCompose(main -> main.property("windowTitle"))
                .thenAccept(title -> logger().info("Main window title (property read): {}", title)));
    }

    @Subscribe
    public void onConnectStatus(ConnectStatusChangeEvent event) {
        note("Connection #" + event.connectionId() + ": " + event.newStatus());
        logger().info("Connection #{} is now {} (error {})", event.connectionId(), event.newStatus(), event.errorNumber());
        if (event.newStatus() != ConnectStatus.CONNECTION_ESTABLISHED) {
            return;
        }
        Ts3Functions sdk = teamSpeak().sdk();
        long connection = event.connectionId();
        try {
            String server = sdk.getServerVariableAsString(connection, VirtualServerProperties.NAME.value());
            String me = sdk.getClientVariableAsString(connection, sdk.getClientID(connection), ClientProperties.NICKNAME.value());
            int clients = sdk.getClientList(connection).length;
            teamSpeak().printToTab(connection, TeamSpeak.MessageTarget.SERVER,
                    "[b]Example module:[/b] connected to " + server + " as " + me + ", " + clients + " client(s) visible. Try /tsjava list");
        } catch (TeamSpeakException e) {
            logger().warn("Could not read server info: {}", e.getMessage());
        }
    }

    /** Cancellable event: messages containing "!hide" never show up in the client. */
    // --- the friendly object layer -----------------------------------------------------------

    @Subscribe
    public void onConnected(ServerConnectedEvent e) {
        Server server = e.server();
        Client me = server.self();
        logger().info("[objects] Connected to \"{}\" as {} in \"{}\"; {} channels, {} clients visible",
                server.name(), me.nickname(), String.join(" / ", me.channel().path()), server.channels().size(), server.clients().size());
        show("You are " + me.nickname() + " in " + me.channel().name() + ". Try writing !ping in the channel chat.");
        for (Channel top : server.rootChannels()) {
            logger().info("[objects]   {} ({} clients{})", top.name(), top.clients().size(), top.children().isEmpty() ? "" : ", " + top.children().size() + " sub-channels");
        }
    }

    @Subscribe
    public void onJoined(ClientJoinedEvent e) {
        note(e.client().nickname() + " joined (" + e.channel().name() + ")");
        logger().info("[objects] {} joined into {}", e.client().nickname(), e.channel().name());
    }

    @Subscribe
    public void onLeft(ClientLeftEvent e) {
        logger().info("[objects] {} left ({}{})", e.nickname(), e.reason(), e.message().isEmpty() ? "" : ": " + e.message());
    }

    @Subscribe
    public void onMoved(ClientMovedEvent e) {
        logger().info("[objects] {} moved {} -> {}{}", e.isSelf() ? "You" : e.client().nickname(), e.from().name(), e.to().name(),
                e.by() == null ? "" : (e.wasKicked() ? " (kicked by " : " (by ") + e.by().nickname() + ")");
        if (e.isSelf()) {
            show("You moved from " + e.from().name() + " to " + e.to().name() + " (" + e.to().clients().size() + " clients there).");
        }
    }

    @Subscribe
    public void onMessage(MessageReceivedEvent e) {
        logger().info("[objects] {} message from {}{}: {}", e.kind(), e.fromName(), e.isOwn() ? " (you)" : "", e.text());
        if (!e.text().trim().equalsIgnoreCase("!ping")) {
            return;
        }
        if (e.isOwn()) {
            show("pong"); // only on your screen, nothing is sent
        } else if (e.kind() == MessageReceivedEvent.Kind.PRIVATE) {
            e.reply("pong from TSJava");
        }
    }

    @Subscribe
    public void onPoked(PokedEvent e) {
        logger().info("[objects] {} poked you: {}", e.fromName(), e.message());
        show(e.fromName() + " poked you: " + e.message());
    }

    @Subscribe
    public void onTextMessage(TextMessageEvent event) {
        if (event.message().contains("!hide")) {
            event.setCancelled(true);
            logger().info("Hid a message from {}", event.fromName());
        }
    }

    private void toggleDock() {
        if (dock == null) {
            dock = ui().dock("Example panel", DockArea.RIGHT, this::dockContent);
            dock.onClosed(() -> {
                logger().info("Example panel closed by the user");
                dock.remove();
                dock = null;
            });
        } else {
            dock.remove();
            dock = null;
        }
    }

    private JComponent dockContent() {
        JPanel panel = new JPanel(new BorderLayout(6, 6));
        panel.setBorder(BorderFactory.createEmptyBorder(8, 8, 8, 8));
        panel.add(new JLabel("<html><b>Swing inside TeamSpeak</b><br>Events seen by the example module:</html>"), BorderLayout.NORTH);
        eventLog.setEditable(false);
        panel.add(new JScrollPane(eventLog), BorderLayout.CENTER);
        JTextField input = new JTextField("Hello from a Swing text field");
        JButton print = new JButton("Print to chat");
        print.addActionListener(e -> teamSpeak().printToCurrentTab(input.getText()));
        JPanel south = new JPanel(new BorderLayout(4, 4));
        south.add(input, BorderLayout.CENTER);
        south.add(print, BorderLayout.EAST);
        panel.add(south, BorderLayout.SOUTH);
        return panel;
    }

    private JComponent chatTab() {
        JPanel tab = new JPanel(new FlowLayout(FlowLayout.LEFT));
        JLabel clock = new JLabel();
        JButton refresh = new JButton("What time is it?");
        refresh.addActionListener(e -> clock.setText("It is " + LocalTime.now().format(DateTimeFormatter.ofPattern("HH:mm:ss")) + " - this tab is Java."));
        tab.add(refresh);
        tab.add(clock);
        return tab;
    }

    /** Adds a line to the dock's event list (any thread). */
    /** Prints a line into the current chat tab, visible only to you. */
    private void show(String text) {
        // Names and messages come from other people: keep their BBCode from being rendered.
        teamSpeak().printToCurrentTab("[color=green][b]Example:[/b][/color] " + text.replace("[", "\\["));
    }

    private void note(String text) {
        String line = LocalTime.now().format(DateTimeFormatter.ofPattern("HH:mm:ss")) + "  " + text + "\n";
        SwingUtilities.invokeLater(() -> eventLog.append(line));
        logger().info(text);
    }

    @Override
    public void onDisable() {
        logger().info("Goodbye!");
    }
}
