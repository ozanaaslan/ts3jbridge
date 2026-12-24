package com.github.ozanaaslan.ts3jbridge.api.client;

import com.github.ozanaaslan.ts3jbridge.api.store.Store;
import java.nio.charset.StandardCharsets;
import java.util.HexFormat;

/**
 * Who may have what a module shares: never people the user has blocked in TeamSpeak, nobody the user has left out,
 * and if wanted only friends. The choice is kept in the store of the module. Any thread may use it.
 */
public final class Audience {

    private static final String LEFT_OUT = "audience.out.";
    private static final String ONLY_FRIENDS = "audience.friends";

    private final Contacts contacts;
    private final Store store;

    public Audience(Contacts contacts, Store store) {
        this.contacts = contacts;
        this.store = store;
    }

    private static String key(String uniqueId) {
        return LEFT_OUT + HexFormat.of().formatHex(uniqueId.getBytes(StandardCharsets.UTF_8));
    }

    public boolean allows(String uniqueId) {
        Contacts.Relation r = contacts.of(uniqueId);
        return r != Contacts.Relation.BLOCKED && !isLeftOut(uniqueId) && (r == Contacts.Relation.FRIEND || !isOnlyFriends());
    }

    public Contacts.Relation relation(String uniqueId) {
        return contacts.of(uniqueId);
    }

    public boolean isLeftOut(String uniqueId) {
        return store.get(key(uniqueId), false);
    }

    public void leaveOut(String uniqueId, boolean out) {
        if (out) {
            store.set(key(uniqueId), true);
        } else {
            store.remove(key(uniqueId));
        }
    }

    public boolean isOnlyFriends() {
        return store.get(ONLY_FRIENDS, false);
    }

    public void setOnlyFriends(boolean only) {
        store.set(ONLY_FRIENDS, only);
    }
}
