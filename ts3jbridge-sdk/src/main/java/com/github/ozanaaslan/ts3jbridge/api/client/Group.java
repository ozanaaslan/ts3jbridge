package com.github.ozanaaslan.ts3jbridge.api.client;

import com.github.ozanaaslan.ts3jbridge.api.event.sdk.ChannelGroupPermListEvent;
import com.github.ozanaaslan.ts3jbridge.api.event.sdk.ChannelGroupPermListFinishedEvent;
import com.github.ozanaaslan.ts3jbridge.api.event.sdk.ServerGroupClientListEvent;
import com.github.ozanaaslan.ts3jbridge.api.event.sdk.ServerGroupPermListEvent;
import com.github.ozanaaslan.ts3jbridge.api.event.sdk.ServerGroupPermListFinishedEvent;
import java.util.List;

/**
 * A server group or channel group. Get it from {@link Server#group}, {@link Server#groups},
 * {@link Server#channelGroup} or {@link Client#groups}.
 *
 * @param type 0 template, 1 regular, 2 ServerQuery
 */
public record Group(Server server, long id, String name, Kind kind, int type) {

    static final int REGULAR = 1;

    public enum Kind {
        SERVER,
        CHANNEL
    }

    /** Somebody in a server group, online or not. */
    public record Member(long databaseId, String nickname, String uniqueId) {}

    /** Whether people can be in it (not a template and not for ServerQuery). */
    public boolean isRegular() {
        return type == REGULAR;
    }

    /** Puts somebody into this group; a channel group is given for the channel they are in. */
    public Action<Void> add(Client client) {
        return kind == Kind.SERVER
                ? server.requests().run(server, "add to group " + name, code -> server.sdk().requestServerGroupAddClient(server.id(), id, client.databaseId(), code))
                : server.requests().run(server, "give channel group " + name, code -> server.sdk().requestSetClientChannelGroup(server.id(),
                        new long[] {id}, new long[] {client.channel().id()}, new long[] {client.databaseId()}, code));
    }

    /** Takes somebody out of this server group. For channel groups, give another group instead. */
    public Action<Void> remove(Client client) {
        return serverOnly("remove from group " + name, code -> server.sdk().requestServerGroupDelClient(server.id(), id, client.databaseId(), code));
    }

    /** Everybody in this server group, also those who are offline. */
    public Action<List<Member>> members() {
        requireServerGroup();
        return server.requests().list(server, "list members of " + name, ServerGroupClientListEvent.class, e -> e.serverGroupID() == id,
                e -> new Member(e.clientDatabaseID(), e.clientNameIdentifier(), e.clientUniqueID()), null,
                code -> server.sdk().requestServerGroupClientList(server.id(), id, 1, code));
    }

    public Action<List<Permission>> permissions() {
        return Permission.named(server, kind == Kind.SERVER
                ? server.requests().list(server, "list group permissions", ServerGroupPermListEvent.class, e -> e.serverGroupID() == id,
                        e -> new Permission.Raw(e.permissionID(), e.permissionValue(), e.permissionNegated() != 0, e.permissionSkip() != 0),
                        ServerGroupPermListFinishedEvent.class, code -> server.sdk().requestServerGroupPermList(server.id(), id, code))
                : server.requests().list(server, "list group permissions", ChannelGroupPermListEvent.class, e -> e.channelGroupID() == id,
                        e -> new Permission.Raw(e.permissionID(), e.permissionValue(), e.permissionNegated() != 0, e.permissionSkip() != 0),
                        ChannelGroupPermListFinishedEvent.class, code -> server.sdk().requestChannelGroupPermList(server.id(), id, code)));
    }

    public Action<Void> setPermission(String permission, int value) {
        return server.requests().run(server, "set permission " + permission, code -> {
            int[] ids = {Permission.id(server, permission)};
            if (kind == Kind.SERVER) {
                server.sdk().requestServerGroupAddPerm(server.id(), id, 0, ids, new int[] {value}, new int[] {0}, new int[] {0}, code);
            } else {
                server.sdk().requestChannelGroupAddPerm(server.id(), id, 0, ids, new int[] {value}, code);
            }
        });
    }

    public Action<Void> removePermission(String permission) {
        return server.requests().run(server, "remove permission " + permission, code -> {
            int[] ids = {Permission.id(server, permission)};
            if (kind == Kind.SERVER) {
                server.sdk().requestServerGroupDelPerm(server.id(), id, 0, ids, code);
            } else {
                server.sdk().requestChannelGroupDelPerm(server.id(), id, 0, ids, code);
            }
        });
    }

    private Action<Void> serverOnly(String what, java.util.function.Consumer<String> call) {
        requireServerGroup();
        return server.requests().run(server, what, call);
    }

    private void requireServerGroup() {
        if (kind != Kind.SERVER) {
            throw new UnsupportedOperationException("Only server groups can do this, '" + name + "' is a channel group");
        }
    }
}
