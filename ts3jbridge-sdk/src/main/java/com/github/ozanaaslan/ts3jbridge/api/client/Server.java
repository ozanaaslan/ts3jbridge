package com.github.ozanaaslan.ts3jbridge.api.client;

import com.github.ozanaaslan.ts3jbridge.api.sdk.ClientProperties;
import com.github.ozanaaslan.ts3jbridge.api.sdk.ClientPropertiesRare;
import com.github.ozanaaslan.ts3jbridge.api.sdk.ConnectStatus;
import com.github.ozanaaslan.ts3jbridge.api.event.sdk.ChannelGroupListEvent;
import com.github.ozanaaslan.ts3jbridge.api.event.sdk.ChannelGroupListFinishedEvent;
import com.github.ozanaaslan.ts3jbridge.api.event.sdk.ServerGroupListEvent;
import com.github.ozanaaslan.ts3jbridge.api.event.sdk.ServerGroupListFinishedEvent;
import com.github.ozanaaslan.ts3jbridge.api.sdk.Ts3Functions;
import com.github.ozanaaslan.ts3jbridge.api.sdk.VirtualServerProperties;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

/** One server connection (server tab). See {@link Servers} for how handles behave. */
public final class Server {

    private final Ts3Functions sdk;
    private final Requests requests;
    private final long id;

    Server(Ts3Functions sdk, Requests requests, long id) {
        this.sdk = sdk;
        this.requests = requests;
        this.id = id;
    }

    Ts3Functions sdk() {
        return sdk;
    }

    Requests requests() {
        return requests;
    }

    /** The connection ID ("server connection handler ID") the SDK and raw events use. */
    public long id() {
        return id;
    }

    /** Whether this server tab still exists. */
    public boolean exists() {
        for (long h : sdk.getServerConnectionHandlerList()) {
            if (h == id) {
                return true;
            }
        }
        return false;
    }

    public ConnectStatus status() {
        ConnectStatus s = ConnectStatus.fromNative(sdk.getConnectionStatus(id));
        return s == null ? ConnectStatus.DISCONNECTED : s;
    }

    /** Fully connected: channels and clients are known. */
    public boolean isConnected() {
        return exists() && status() == ConnectStatus.CONNECTION_ESTABLISHED;
    }

    /** Whether this is the tab the user is looking at. */
    public boolean isCurrent() {
        return sdk.getCurrentServerConnectionHandlerID() == id;
    }

    public String name() {
        return sdk.getServerVariableAsString(id, VirtualServerProperties.NAME.value());
    }

    public String welcomeMessage() {
        return sdk.getServerVariableAsString(id, VirtualServerProperties.WELCOMEMESSAGE.value());
    }

    public String platform() {
        return sdk.getServerVariableAsString(id, VirtualServerProperties.PLATFORM.value());
    }

    public String version() {
        return sdk.getServerVariableAsString(id, VirtualServerProperties.VERSION.value());
    }

    public String uniqueId() {
        return sdk.getServerVariableAsString(id, VirtualServerProperties.UNIQUE_IDENTIFIER.value());
    }

    // --- channels -------------------------------------------------------------------------

    public List<Channel> channels() {
        List<Channel> list = new ArrayList<>();
        for (long c : sdk.getChannelList(id)) {
            list.add(new Channel(this, c));
        }
        return list;
    }

    /** Channels without a parent, in the server's order. */
    public List<Channel> rootChannels() {
        return Channel.ordered(channels().stream().filter(c -> c.parentId() == 0).toList());
    }

    /** The channel with this ID (as in events), without checking that it exists. */
    public Channel channel(long channelId) {
        return new Channel(this, channelId);
    }

    /** The first channel with exactly this name (case ignored), anywhere in the tree. */
    public Optional<Channel> channelNamed(String name) {
        return channels().stream().filter(c -> c.name().equalsIgnoreCase(name)).findFirst();
    }

    /** A channel by its path from the top, e.g. {@code channelAt("Gaming", "Room 1")}. */
    public Optional<Channel> channelAt(String... path) {
        try {
            long c = sdk.getChannelIDFromChannelNames(id, path);
            return c == 0 ? Optional.empty() : Optional.of(new Channel(this, c));
        } catch (RuntimeException e) {
            return Optional.empty();
        }
    }

    // --- clients --------------------------------------------------------------------------

    /** Clients this connection can see (those in subscribed channels, plus yourself). */
    public List<Client> clients() {
        List<Client> list = new ArrayList<>();
        for (int c : sdk.getClientList(id)) {
            list.add(new Client(this, c));
        }
        return list;
    }

    /** The client with this ID (as in events), without checking that it exists. */
    public Client client(int clientId) {
        return new Client(this, clientId);
    }

    /** Yourself on this server. */
    public Client self() {
        return new Client(this, sdk.getClientID(id));
    }

    /** A visible client by unique identity. */
    public Optional<Client> clientByUid(String uniqueId) {
        return clients().stream().filter(c -> c.uniqueId().equals(uniqueId)).findFirst();
    }

    /** Visible clients whose nickname contains this text (case ignored). */
    public List<Client> findClients(String nicknamePart) {
        String part = nicknamePart.toLowerCase();
        return clients().stream().filter(c -> c.nickname().toLowerCase().contains(part)).toList();
    }

    /** The channel you are in. */
    public Channel currentChannel() {
        return self().channel();
    }

    // --- actions --------------------------------------------------------------------------

    /** Sends a message to the server chat. */
    public Action<Void> sendMessage(String text) {
        return requests.run(this, "send message", code -> sdk.requestSendServerTextMsg(id, text, code));
    }

    /**
     * Sends a raw text to the ts3jbridge plugin of others, who get a {@link com.github.ozanaaslan.ts3jbridge.api.event.sdk.PluginCommandEvent}.
     * Modules usually use {@link com.github.ozanaaslan.ts3jbridge.api.peer.Peers} instead.
     *
     * @param target {@code CURRENT_CHANNEL}, {@code SERVER} or {@code CLIENT}
     * @param to     the receivers for {@code CLIENT}, otherwise nobody
     */
    public Action<Void> sendPluginCommand(String command, com.github.ozanaaslan.ts3jbridge.api.sdk.PluginTargetMode target, Client... to) {
        String plugin = requests.pluginId();
        return requests.run(this, "send to other plugins", code -> {
            if (plugin == null) {
                throw new IllegalStateException("TeamSpeak has not finished starting the plugin");
            }
            sdk.sendPluginCommand(id, plugin, command, target.value(), java.util.Arrays.stream(to).mapToInt(Client::id).toArray(), code);
        });
    }

    /** Shows a line in this tab's server chat, only for you. */
    public void print(String text) {
        sdk.printMessage(id, text, com.github.ozanaaslan.ts3jbridge.api.sdk.PluginMessageTarget.SERVER);
    }

    public Action<Void> setNickname(String nickname) {
        return requests.run(this, "change nickname", code -> {
            sdk.setClientSelfVariableAsString(id, ClientProperties.NICKNAME.value(), nickname);
            sdk.flushClientSelfUpdates(id, code);
        });
    }

    /** Sets you away with a message, or back (null). */
    public Action<Void> setAway(String messageOrNull) {
        return requests.run(this, "change away status", code -> {
            sdk.setClientSelfVariableAsInt(id, ClientPropertiesRare.AWAY.value(), messageOrNull == null ? 0 : 1);
            sdk.setClientSelfVariableAsString(id, ClientPropertiesRare.AWAY_MESSAGE.value(), messageOrNull == null ? "" : messageOrNull);
            sdk.flushClientSelfUpdates(id, code);
        });
    }

    /** Mutes or unmutes your microphone on this server. */
    public Action<Void> setMicrophoneMuted(boolean muted) {
        return requests.run(this, "mute microphone", code -> {
            sdk.setClientSelfVariableAsInt(id, ClientProperties.INPUT_MUTED.value(), muted ? 1 : 0);
            sdk.flushClientSelfUpdates(id, code);
        });
    }

    /** Mutes or unmutes your speakers on this server. */
    public Action<Void> setSpeakersMuted(boolean muted) {
        return requests.run(this, "mute speakers", code -> {
            sdk.setClientSelfVariableAsInt(id, ClientProperties.OUTPUT_MUTED.value(), muted ? 1 : 0);
            sdk.flushClientSelfUpdates(id, code);
        });
    }

    // --- groups, bans, permissions, channels --------------------------------------------------

    /** The server groups. */
    public Action<List<Group>> groups() {
        return requests.list(this, "list server groups", ServerGroupListEvent.class, e -> true,
                e -> new Group(this, e.serverGroupID(), e.name(), Group.Kind.SERVER, e.type()), ServerGroupListFinishedEvent.class,
                code -> sdk.requestServerGroupList(id, code));
    }

    /** The channel groups. */
    public Action<List<Group>> channelGroups() {
        return requests.list(this, "list channel groups", ChannelGroupListEvent.class, e -> true,
                e -> new Group(this, e.channelGroupID(), e.name(), Group.Kind.CHANNEL, e.type()), ChannelGroupListFinishedEvent.class,
                code -> sdk.requestChannelGroupList(id, code));
    }

    /** A regular server group by its exact name (upper and lower case do not matter); fails if there is none. */
    public Action<Group> group(String name) {
        return groups().map(all -> all.stream().filter(g -> g.isRegular() && g.name().equalsIgnoreCase(name)).findFirst()
                .orElseThrow(() -> new ActionException("find server group", "there is no server group '" + name + "'")));
    }

    /** A regular channel group by its exact name; fails if there is none. */
    public Action<Group> channelGroup(String name) {
        return channelGroups().map(all -> all.stream().filter(g -> g.isRegular() && g.name().equalsIgnoreCase(name)).findFirst()
                .orElseThrow(() -> new ActionException("find channel group", "there is no channel group '" + name + "'")));
    }

    /** All bans. Needs the permission to see them. */
    public Action<List<Ban>> bans() {
        return Ban.list(this, 0);
    }

    /** Bans somebody who may not be online by unique ID. {@code seconds} 0: forever. */
    public Action<Void> ban(String uniqueId, long seconds, String reason) {
        return requests.run(this, "ban", code -> sdk.banadd(id, "", "", uniqueId, "", seconds, reason == null ? "" : reason, code));
    }

    /**
     * Your own value of a permission as far as the client knows it, by name, e.g.
     * {@code i_client_kick_from_server_power}; 0 if you do not have it or the name is unknown.
     */
    public int myPermission(String permissionName) {
        try {
            return sdk.getClientNeededPermission(id, permissionName);
        } catch (com.github.ozanaaslan.ts3jbridge.api.sdk.TeamSpeakException e) {
            return 0;
        }
    }

    /** Starts a new channel: {@code server.newChannel("Room").topic("Hello").save()}. Temporary unless you say otherwise. */
    public ChannelEdit newChannel(String name) {
        return new ChannelEdit(this, null).name(name);
    }

    @Override
    public boolean equals(Object o) {
        return o instanceof Server s && s.id == id;
    }

    @Override
    public int hashCode() {
        return Long.hashCode(id);
    }

    @Override
    public String toString() {
        return "Server#" + id;
    }
}
