package com.github.ozanaaslan.ts3jbridge.example;

import com.github.ozanaaslan.ts3jbridge.api.TeamSpeak;
import com.github.ozanaaslan.ts3jbridge.api.event.Subscribe;
import com.github.ozanaaslan.ts3jbridge.api.client.Channel;
import com.github.ozanaaslan.ts3jbridge.api.client.Client;
import com.github.ozanaaslan.ts3jbridge.api.client.Server;
import com.github.ozanaaslan.ts3jbridge.api.event.client.ClientJoinedEvent;
import com.github.ozanaaslan.ts3jbridge.api.event.client.ClientLeftEvent;
import com.github.ozanaaslan.ts3jbridge.api.event.client.ClientMovedEvent;
import com.github.ozanaaslan.ts3jbridge.api.event.client.MessageReceivedEvent;
import com.github.ozanaaslan.ts3jbridge.api.event.client.PokedEvent;
import com.github.ozanaaslan.ts3jbridge.api.event.client.ServerConnectedEvent;
import com.github.ozanaaslan.ts3jbridge.api.event.sdk.ConnectStatusChangeEvent;
import com.github.ozanaaslan.ts3jbridge.api.event.sdk.CurrentServerConnectionChangedEvent;
import com.github.ozanaaslan.ts3jbridge.api.event.sdk.TextMessageEvent;
import com.github.ozanaaslan.ts3jbridge.api.module.Module;
import com.github.ozanaaslan.ts3jbridge.api.sdk.ClientProperties;
import com.github.ozanaaslan.ts3jbridge.api.sdk.ConnectStatus;
import com.github.ozanaaslan.ts3jbridge.api.sdk.TeamSpeakException;
import com.github.ozanaaslan.ts3jbridge.api.sdk.Ts3Functions;
import com.github.ozanaaslan.ts3jbridge.api.sdk.VirtualServerProperties;
import com.github.ozanaaslan.ts3jbridge.api.ui.DockArea;
import com.github.ozanaaslan.ts3jbridge.api.ui.KnownObjects;
import com.github.ozanaaslan.ts3jbridge.api.ui.Panel;
import com.github.ozanaaslan.ts3jbridge.api.ui.Placement;
import com.github.ozanaaslan.ts3jbridge.api.ui.Section;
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
        hooks().clientMenu("Example: who is this?", c -> say(c.nickname() + " is in " + c.channel().name() + ", client ID " + c.id()));
        hooks().channelMenu("Example: about this channel", c -> say(String.join(" / ", c.path()) + ": " + c.clients().size() + " clients you can see"));
        hooks().hotkey("hello", "Example module: say hello", () -> say("Hello from your hotkey"));
        hooks().clientInfo(c -> "Client ID " + c.id() + (c.isTalking() ? ", talking" : ""));
        hooks().channelInfo(c -> "Path: " + String.join(" / ", c.path()).replace("[", "\\["));
        ui().objects().onObject("QDialog", d -> logger().info("Dialog opened: {} \"{}\"", d.className(), d.objectName()));

        // 4) Client internals beyond the plugin SDK: signals, slots and properties by name
        ui().objects().onSignal(KnownObjects.SERVER_VIEW_MANAGER, KnownObjects.CURRENT_SERVER_VIEW_CHANGED,
                e -> note("Server tab switched (client signal): " + e.arg(0)));
        ui().objects().onSignal(KnownObjects.SERVER_VIEW_MANAGER, KnownObjects.SERVER_STATUS_CHANGED,
                e -> note("Server #" + e.arg(0) + " status " + e.arg(1) + " (client signal)"));
        ui().objects().onSignal(KnownObjects.MAIN_WINDOW, KnownObjects.SERVER_LOG_MESSAGE,
                e -> logger().debug("Server log: {} values", e.arguments().size()));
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
                    "[b]Example module:[/b] connected to " + server + " as " + me + ", " + clients + " client(s) visible. Try /ts3jbridge list");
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
        say("You are " + me.nickname() + " in " + me.channel().name() + ". Try writing !ping in the channel chat.");
        for (Channel top : server.rootChannels()) {
            logger().info("[objects]   {} ({} clients{})", top.name(), top.clients().size(), top.children().isEmpty() ? "" : ", " + top.children().size() + " sub-channels");
        }
    }

    @Subscribe
    public void onJoined(ClientJoinedEvent e) {
        note(e.client().nickname() + " joined (" + e.channel().name() + ")");

    }

    @Subscribe
    public void onLeft(ClientLeftEvent e) {
        note(e.nickname() + " left (" + e.reason() + ")");
    }

    @Subscribe
    public void onMoved(ClientMovedEvent e) {
        note((e.isSelf() ? "You" : e.client().nickname()) + " moved " + e.from().name() + " -> " + e.to().name()
                + (e.by() == null ? "" : (e.wasKicked() ? " (kicked by " : " (by ") + e.by().nickname() + ")"));
        if (e.isSelf()) {
            say("You moved from " + e.from().name() + " to " + e.to().name() + " (" + e.to().clients().size() + " clients there).");
        }
    }

    /** What people write is nobody else's business: modules should not log messages. */
    @Subscribe
    public void onMessage(MessageReceivedEvent e) {
        if (e.isOwn() && e.text().trim().equalsIgnoreCase("!ping")) {
            say("pong"); // only on your screen, nothing is sent
        }
    }

    @Subscribe
    public void onPoked(PokedEvent e) {

        say(e.fromName() + " poked you: " + e.message());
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

    /** Prints a line into the current chat tab, visible only to you. */
    private void say(String text) {
        // Names and messages come from other people: keep their BBCode from being rendered.
        teamSpeak().printToCurrentTab("[color=green][b]Example:[/b][/color] " + text.replace("[", "\\["));
    }

    /** Adds a line to the dock's event list (any thread). */
    private void note(String text) {
        String line = LocalTime.now().format(DateTimeFormatter.ofPattern("HH:mm:ss")) + "  " + text + "\n";
        SwingUtilities.invokeLater(() -> eventLog.append(line)); // on screen only, not in the log file
    }

    @Override
    public void onDisable() {
        logger().info("Goodbye!");
    }
}
