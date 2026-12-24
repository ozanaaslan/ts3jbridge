package com.github.ozanaaslan.ts3jbridge.api.client;

import java.util.List;

/**
 * A permission and its value, as set for a group or a person.
 *
 * @param name    e.g. {@code i_channel_join_power}
 * @param value   a number; 1 or 0 for permissions that start with {@code b_}
 * @param negated the lowest instead of the highest value counts
 * @param skip    channel groups do not override it
 */
public record Permission(String name, int value, boolean negated, boolean skip) {

    record Raw(int id, int value, boolean negated, boolean skip) {}

    /** Permissions arrive with numbers only; adds the names. */
    static Action<List<Permission>> named(Server server, Action<List<Raw>> raw) {
        return raw.then(rows -> server.requests().permissionNames(server).map(names -> rows.stream()
                .map(r -> new Permission(names.getOrDefault(r.id, "#" + r.id), r.value, r.negated, r.skip)).toList()));
    }

    static int id(Server server, String name) {
        try {
            return server.sdk().getPermissionIDByName(server.id(), name);
        } catch (com.github.ozanaaslan.ts3jbridge.api.sdk.TeamSpeakException e) {
            throw new IllegalArgumentException("there is no permission '" + name + "'", e);
        }
    }
}
