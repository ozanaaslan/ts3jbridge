package com.github.ozanaaslan.ts3jbridge.api.client;

/** The user's contacts in TeamSpeak: who is a friend, who is blocked. Read only. */
@FunctionalInterface
public interface Contacts {

    enum Relation {
        FRIEND,
        BLOCKED,
        /** Neither, or not in the contacts at all. */
        NONE
    }

    /** @param uniqueId of the person, see {@link Client#uniqueId()} */
    Relation of(String uniqueId);

    default boolean isFriend(Client client) {
        return of(client.uniqueId()) == Relation.FRIEND;
    }

    default boolean isBlocked(Client client) {
        return of(client.uniqueId()) == Relation.BLOCKED;
    }
}
