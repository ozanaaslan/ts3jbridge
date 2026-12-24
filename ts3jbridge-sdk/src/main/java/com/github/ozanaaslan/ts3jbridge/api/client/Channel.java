package com.github.ozanaaslan.ts3jbridge.api.client;

import com.github.ozanaaslan.ts3jbridge.api.sdk.ChannelProperties;
import com.github.ozanaaslan.ts3jbridge.api.sdk.ChannelPropertiesRare;
import com.github.ozanaaslan.ts3jbridge.api.sdk.Ts3Functions;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/** One channel on a {@link Server}. See {@link Servers} for how handles behave. */
public final class Channel {

    private final Server server;
    private final long id;

    Channel(Server server, long id) {
        this.server = server;
        this.id = id;
    }

    private Ts3Functions sdk() {
        return server.sdk();
    }

    public Server server() {
        return server;
    }

    public long id() {
        return id;
    }

    /** Whether the channel still exists (and this connection knows it). */
    public boolean exists() {
        for (long c : sdk().getChannelList(server.id())) {
            if (c == id) {
                return true;
            }
        }
        return false;
    }

    public String name() {
        return string(ChannelProperties.NAME.value());
    }

    public String topic() {
        return string(ChannelProperties.TOPIC.value());
    }

    /**
     * The description, if the client already has it; the client loads descriptions on demand,
     * {@link #requestDescription()} asks the server for it (a ChannelDescriptionUpdateEvent follows).
     */
    public String description() {
        return string(ChannelProperties.DESCRIPTION.value());
    }

    public void requestDescription() {
        sdk().requestChannelDescription(server.id(), id, null);
    }

    public boolean isDefault() {
        return flag(ChannelProperties.FLAG_DEFAULT.value());
    }

    public boolean hasPassword() {
        return flag(ChannelProperties.FLAG_PASSWORD.value());
    }

    public boolean isPermanent() {
        return flag(ChannelProperties.FLAG_PERMANENT.value());
    }

    public boolean isSemiPermanent() {
        return flag(ChannelProperties.FLAG_SEMI_PERMANENT.value());
    }

    /** Temporary channels disappear when the last client leaves. */
    public boolean isTemporary() {
        return !isPermanent() && !isSemiPermanent();
    }

    /** Maximum clients, or -1 for unlimited. */
    public int maxClients() {
        if (flag(ChannelPropertiesRare.FLAG_MAXCLIENTS_UNLIMITED.value())) {
            return -1;
        }
        return sdk().getChannelVariableAsInt(server.id(), id, ChannelProperties.MAXCLIENTS.value());
    }

    public int neededTalkPower() {
        return sdk().getChannelVariableAsInt(server.id(), id, ChannelPropertiesRare.NEEDED_TALK_POWER.value());
    }

    /** Whether you are subscribed, i.e. see the clients inside. */
    public boolean isSubscribed() {
        return flag(ChannelPropertiesRare.FLAG_ARE_SUBSCRIBED.value());
    }

    // --- tree -----------------------------------------------------------------------------

    long parentId() {
        return sdk().getParentChannelOfChannel(server.id(), id);
    }

    /** The parent channel, empty at the top level. */
    public Optional<Channel> parent() {
        long p = parentId();
        return p == 0 ? Optional.empty() : Optional.of(new Channel(server, p));
    }

    /** Direct sub-channels, in the server's order. */
    public List<Channel> children() {
        return ordered(server.channels().stream().filter(c -> c.parentId() == id).toList());
    }

    /** Names from the top level down to this channel. */
    public List<String> path() {
        List<String> names = new ArrayList<>();
        for (Optional<Channel> c = Optional.of(this); c.isPresent(); c = c.get().parent()) {
            names.add(c.get().name());
        }
        Collections.reverse(names);
        return names;
    }

    /** Visible clients in this channel. */
    public List<Client> clients() {
        int[] ids = sdk().getChannelClientList(server.id(), id);
        List<Client> list = new ArrayList<>(ids == null ? 0 : ids.length);
        if (ids != null) {
            for (int c : ids) {
                list.add(new Client(server, c));
            }
        }
        return list;
    }

    // --- actions --------------------------------------------------------------------------

    /** Moves you into this channel. */
    public Action<Void> join() {
        return join("");
    }

    public Action<Void> join(String password) {
        return server.requests().run(server, "join", code -> sdk().requestClientMove(server.id(), sdk().getClientID(server.id()), id, password == null ? "" : password, code));
    }

    /** Sends a message to this channel's chat; the server only allows it for the channel you are in. */
    public Action<Void> sendMessage(String text) {
        return server.requests().run(server, "send message", code -> sdk().requestSendChannelTextMsg(server.id(), text, id, code));
    }

    public Action<Void> subscribe() {
        return server.requests().run(server, "subscribe", code -> sdk().requestChannelSubscribe(server.id(), new long[] {id}, code));
    }

    public Action<Void> unsubscribe() {
        return server.requests().run(server, "unsubscribe", code -> sdk().requestChannelUnsubscribe(server.id(), new long[] {id}, code));
    }

    /** Starts changing this channel: {@code channel.edit().topic("New topic").save()}. */
    public ChannelEdit edit() {
        return new ChannelEdit(server, this);
    }

    /** Deletes the channel. {@code force}: also with people in it. */
    public Action<Void> delete(boolean force) {
        return server.requests().run(server, "delete channel", code -> sdk().requestChannelDelete(server.id(), id, force ? 1 : 0, code));
    }

    // --- files ----------------------------------------------------------------------------

    /** The files and folders in a folder of this channel; {@code "/"} is the top. */
    public Action<List<RemoteFile>> files(String folder) {
        String path = RemoteFile.folder(folder);
        return server.requests().list(server, "list files", com.github.ozanaaslan.ts3jbridge.api.event.sdk.FileListEvent.class, e -> e.channelID() == id && RemoteFile.folder(e.path()).equals(path),
                e -> new RemoteFile(this, path, e.name(), e.size(), java.time.Instant.ofEpochSecond(e.datetime()), e.type() == 0),
                com.github.ozanaaslan.ts3jbridge.api.event.sdk.FileListFinishedEvent.class, code -> sdk().requestFileList(server.id(), id, "", RemoteFile.sdkPath(path), code));
    }

    /** Uploads a file into a folder of this channel, replacing one with the same name. Done when the transfer is. */
    public Action<Void> upload(java.nio.file.Path file, String folder) {
        String remote = RemoteFile.folder(folder) + file.getFileName();
        return server.requests().transfer(server, "upload " + file.getFileName(), code -> sdk().sendFile(server.id(), id, "", remote, 1, 0,
                file.toAbsolutePath().getParent().toString(), code));
    }

    /** Creates a folder, e.g. {@code "/pictures"}. */
    public Action<Void> createFolder(String folder) {
        String path = RemoteFile.folder(folder);
        return server.requests().run(server, "create folder", code -> sdk().requestCreateDirectory(server.id(), id, "",
                RemoteFile.sdkPath(path), code));
    }

    // --- helpers --------------------------------------------------------------------------

    private String string(int flag) {
        return sdk().getChannelVariableAsString(server.id(), id, flag);
    }

    private boolean flag(int flag) {
        return sdk().getChannelVariableAsInt(server.id(), id, flag) != 0;
    }

    /** Sorts siblings by CHANNEL_ORDER: each channel names the one it comes after (0 = first). */
    static List<Channel> ordered(List<Channel> siblings) {
        Map<Long, Channel> byPrevious = new HashMap<>();
        for (Channel c : siblings) {
            byPrevious.put(c.sdk().getChannelVariableAsUInt64(c.server.id(), c.id, ChannelProperties.ORDER.value()), c);
        }
        List<Channel> sorted = new ArrayList<>(siblings.size());
        long previous = 0;
        while (sorted.size() < siblings.size()) {
            Channel next = byPrevious.remove(previous);
            if (next == null) {
                break; // inconsistent order data: append the rest as they came
            }
            sorted.add(next);
            previous = next.id;
        }
        for (Channel c : siblings) {
            if (!sorted.contains(c)) {
                sorted.add(c);
            }
        }
        return sorted;
    }

    @Override
    public boolean equals(Object o) {
        return o instanceof Channel c && c.id == id && c.server.equals(server);
    }

    @Override
    public int hashCode() {
        return Long.hashCode(id) * 31 + server.hashCode();
    }

    @Override
    public String toString() {
        return "Channel#" + id + "@" + server.id();
    }
}
