package com.github.ozanaaslan.ts3jbridge.api.client;

import com.github.ozanaaslan.ts3jbridge.api.sdk.ClientProperties;
import com.github.ozanaaslan.ts3jbridge.api.sdk.ClientPropertiesRare;
import com.github.ozanaaslan.ts3jbridge.api.sdk.Ts3Functions;
import java.util.ArrayList;
import java.util.List;

/** One client (user) on a {@link Server}, possibly yourself. See {@link Servers} for how handles behave. */
public final class Client {

    private final Server server;
    private final int id;

    Client(Server server, int id) {
        this.server = server;
        this.id = id;
    }

    private Ts3Functions sdk() {
        return server.sdk();
    }

    public Server server() {
        return server;
    }

    /** The client ID on this server; it changes with every connection. Use {@link #uniqueId()} to recognise people. */
    public int id() {
        return id;
    }

    /** Whether this connection still sees the client. */
    public boolean exists() {
        for (int c : sdk().getClientList(server.id())) {
            if (c == id) {
                return true;
            }
        }
        return false;
    }

    public boolean isSelf() {
        return sdk().getClientID(server.id()) == id;
    }

    public String nickname() {
        return string(ClientProperties.NICKNAME.value());
    }

    /** The unique identity, the same on every server and connection. */
    public String uniqueId() {
        return string(ClientProperties.UNIQUE_IDENTIFIER.value());
    }

    public Channel channel() {
        return new Channel(server, sdk().getChannelOfClient(server.id(), id));
    }

    public boolean isTalking() {
        return flag(ClientProperties.FLAG_TALKING.value());
    }

    public boolean isMicrophoneMuted() {
        return flag(ClientProperties.INPUT_MUTED.value());
    }

    public boolean isSpeakersMuted() {
        return flag(ClientProperties.OUTPUT_MUTED.value());
    }

    /** Whether you muted this client locally. */
    public boolean isMutedByMe() {
        return flag(ClientProperties.IS_MUTED.value());
    }

    public boolean isRecording() {
        return flag(ClientProperties.IS_RECORDING.value());
    }

    public boolean isAway() {
        return flag(ClientPropertiesRare.AWAY.value());
    }

    public String awayMessage() {
        return string(ClientPropertiesRare.AWAY_MESSAGE.value());
    }

    /** True for ServerQuery clients (bots, scripts) rather than people. */
    public boolean isServerQuery() {
        return sdk().getClientVariableAsInt(server.id(), id, ClientPropertiesRare.TYPE.value()) == 1;
    }

    public String platform() {
        return string(ClientProperties.PLATFORM.value());
    }

    public String version() {
        return string(ClientProperties.VERSION.value());
    }

    /** Two-letter country code, may be empty. */
    public String country() {
        return string(ClientPropertiesRare.COUNTRY.value());
    }

    public String description() {
        return string(ClientPropertiesRare.DESCRIPTION.value());
    }

    public long databaseId() {
        return sdk().getClientVariableAsUInt64(server.id(), id, ClientPropertiesRare.DATABASE_ID.value());
    }

    public int talkPower() {
        return sdk().getClientVariableAsInt(server.id(), id, ClientPropertiesRare.TALK_POWER.value());
    }

    public boolean isPrioritySpeaker() {
        return flag(ClientPropertiesRare.IS_PRIORITY_SPEAKER.value());
    }

    public boolean isChannelCommander() {
        return flag(ClientPropertiesRare.IS_CHANNEL_COMMANDER.value());
    }

    /** Server group IDs. */
    public List<Long> serverGroups() {
        List<Long> groups = new ArrayList<>();
        for (String part : string(ClientPropertiesRare.SERVERGROUPS.value()).split(",")) {
            if (!part.isBlank()) {
                try {
                    groups.add(Long.parseLong(part.trim()));
                } catch (NumberFormatException ignored) {
                    // not a group ID
                }
            }
        }
        return groups;
    }

    public long channelGroup() {
        return sdk().getClientVariableAsUInt64(server.id(), id, ClientPropertiesRare.CHANNEL_GROUP_ID.value());
    }

    // --- actions --------------------------------------------------------------------------

    /** Sends a private message. */
    public Action<Void> sendMessage(String text) {
        return server.requests().run(server, "send message", code -> sdk().requestSendPrivateTextMsg(server.id(), text, id, code));
    }

    public Action<Void> poke(String message) {
        return server.requests().run(server, "poke", code -> sdk().requestClientPoke(server.id(), id, message, code));
    }

    /** Moves this client (yourself, or someone else if you have the permission). */
    public Action<Void> moveTo(Channel channel) {
        return moveTo(channel, "");
    }

    public Action<Void> moveTo(Channel channel, String password) {
        return server.requests().run(server, "move", code -> sdk().requestClientMove(server.id(), id, channel.id(), password == null ? "" : password, code));
    }

    public Action<Void> kickFromChannel(String reason) {
        return server.requests().run(server, "kick from channel", code -> sdk().requestClientKickFromChannel(server.id(), id, reason == null ? "" : reason, code));
    }

    public Action<Void> kickFromServer(String reason) {
        return server.requests().run(server, "kick from server", code -> sdk().requestClientKickFromServer(server.id(), id, reason == null ? "" : reason, code));
    }

    /** Mutes or unmutes this client for you only. */
    public Action<Void> setMutedByMe(boolean muted) {
        return server.requests().local("mute", () -> {
            if (muted) {
                sdk().requestMuteClients(server.id(), new int[] {id}, null);
            } else {
                sdk().requestUnmuteClients(server.id(), new int[] {id}, null);
            }
        });
    }

    /** Bans this person. {@code seconds} 0: forever. */
    public Action<Void> ban(long seconds, String reason) {
        return server.requests().run(server, "ban", code -> sdk().banclient(server.id(), id, seconds, reason == null ? "" : reason, code));
    }

    /** Changes the description others see for this person. */
    public Action<Void> setDescription(String text) {
        return server.requests().run(server, "change description", code -> sdk().requestClientEditDescription(server.id(), id, text, code));
    }

    /** The server groups with their names. */
    public List<Group> groups() {
        List<Group> groups = new ArrayList<>();
        for (long group : serverGroups()) {
            String name;
            try {
                name = sdk().getServerGroupNameByID(server.id(), (int) group);
            } catch (RuntimeException unknown) {
                name = "";
            }
            groups.add(new Group(server, group, name, Group.Kind.SERVER, Group.REGULAR));
        }
        return groups;
    }

    /** Whether this person is in the server group with this name (upper and lower case do not matter). */
    public boolean isInGroup(String name) {
        return groups().stream().anyMatch(g -> g.name().equalsIgnoreCase(name));
    }

    /** Permissions set for this person alone, without those from groups. */
    public Action<List<Permission>> permissions() {
        long db = databaseId();
        return Permission.named(server, server.requests().list(server, "list client permissions", com.github.ozanaaslan.ts3jbridge.api.event.sdk.ClientPermListEvent.class,
                e -> e.clientDatabaseID() == db, e -> new Permission.Raw(e.permissionID(), e.permissionValue(), e.permissionNegated() != 0, e.permissionSkip() != 0),
                com.github.ozanaaslan.ts3jbridge.api.event.sdk.ClientPermListFinishedEvent.class, code -> sdk().requestClientPermList(server.id(), db, code)));
    }

    /** Sets a permission for this person alone. */
    public Action<Void> setPermission(String name, int value) {
        return server.requests().run(server, "set permission", code -> sdk().requestClientAddPerm(server.id(), databaseId(),
                new int[] {Permission.id(server, name)}, new int[] {value}, new int[] {0}, code));
    }

    /** Removes a permission set for this person alone. */
    public Action<Void> removePermission(String name) {
        return server.requests().run(server, "remove permission", code -> sdk().requestClientDelPerm(server.id(), databaseId(),
                new int[] {Permission.id(server, name)}, code));
    }

    // --- helpers --------------------------------------------------------------------------

    // Your own values come from the "self" functions where the SDK keeps them (mute state, nickname
    // before the server confirmed it), otherwise from the server's view like everyone else's.
    private String string(int flag) {
        if (isSelf()) {
            try {
                return sdk().getClientSelfVariableAsString(server.id(), flag);
            } catch (RuntimeException notASelfVariable) {
                // fall through
            }
        }
        return sdk().getClientVariableAsString(server.id(), id, flag);
    }

    private boolean flag(int flag) {
        if (isSelf()) {
            try {
                return sdk().getClientSelfVariableAsInt(server.id(), flag) != 0;
            } catch (RuntimeException notASelfVariable) {
                // fall through
            }
        }
        return sdk().getClientVariableAsInt(server.id(), id, flag) != 0;
    }

    @Override
    public boolean equals(Object o) {
        return o instanceof Client c && c.id == id && c.server.equals(server);
    }

    @Override
    public int hashCode() {
        return id * 31 + server.hashCode();
    }

    @Override
    public String toString() {
        return "Client#" + id + "@" + server.id();
    }
}
