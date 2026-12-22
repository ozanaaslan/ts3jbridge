package dev.tsjava.api.client;

import dev.tsjava.api.sdk.ClientProperties;
import dev.tsjava.api.sdk.ClientPropertiesRare;
import dev.tsjava.api.sdk.ConnectStatus;
import dev.tsjava.api.sdk.Ts3Functions;
import dev.tsjava.api.sdk.VirtualServerProperties;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

/** One server connection (server tab). See {@link Servers} for how handles behave. */
public final class Server {

    private final Ts3Functions sdk;
    private final long id;

    Server(Ts3Functions sdk, long id) {
        this.sdk = sdk;
        this.id = id;
    }

    Ts3Functions sdk() {
        return sdk;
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
    public void sendMessage(String text) {
        sdk.requestSendServerTextMsg(id, text, null);
    }

    /** Shows a line in this tab's server chat, only for you. */
    public void print(String text) {
        sdk.printMessage(id, text, dev.tsjava.api.sdk.PluginMessageTarget.SERVER);
    }

    public void setNickname(String nickname) {
        sdk.setClientSelfVariableAsString(id, ClientProperties.NICKNAME.value(), nickname);
        sdk.flushClientSelfUpdates(id, null);
    }

    /** Sets you away with a message, or back (null). */
    public void setAway(String messageOrNull) {
        sdk.setClientSelfVariableAsInt(id, ClientPropertiesRare.AWAY.value(), messageOrNull == null ? 0 : 1);
        sdk.setClientSelfVariableAsString(id, ClientPropertiesRare.AWAY_MESSAGE.value(), messageOrNull == null ? "" : messageOrNull);
        sdk.flushClientSelfUpdates(id, null);
    }

    /** Mutes or unmutes your microphone on this server. */
    public void setMicrophoneMuted(boolean muted) {
        sdk.setClientSelfVariableAsInt(id, ClientProperties.INPUT_MUTED.value(), muted ? 1 : 0);
        sdk.flushClientSelfUpdates(id, null);
    }

    /** Mutes or unmutes your speakers on this server. */
    public void setSpeakersMuted(boolean muted) {
        sdk.setClientSelfVariableAsInt(id, ClientProperties.OUTPUT_MUTED.value(), muted ? 1 : 0);
        sdk.flushClientSelfUpdates(id, null);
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
