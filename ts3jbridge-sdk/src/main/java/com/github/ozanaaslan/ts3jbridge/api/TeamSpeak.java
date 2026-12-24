package com.github.ozanaaslan.ts3jbridge.api;

/**
 * Entry point to the TeamSpeak 3 client.
 *
 * <p>This first version offers the basics; it grows into the full object
 * model ({@code Connection}, {@code Channel}, {@code Client}, ...) and the
 * complete low-level function table in later versions.
 */
public interface TeamSpeak {

    /** Prints a message (BBCode allowed) into the chat tab the user is looking at. */
    void printToCurrentTab(String message);

    /** Prints a message into the server or channel tab of a connection. */
    void printToTab(long connectionId, MessageTarget target, String message);

    /** ID of the server connection tab currently selected in the client (0 if none). */
    long currentConnectionId();

    /** Version string of the TeamSpeak client library, e.g. "3.6.2 [Build: ...]". */
    String clientLibVersion();

    /**
     * Every client function of the TeamSpeak SDK, 1:1 ({@code struct TS3Functions}).
     * Low level: IDs, property flags and error codes as in the C SDK.
     */
    com.github.ozanaaslan.ts3jbridge.api.sdk.Ts3Functions sdk();

    /** Server tabs, channels and clients as objects; the friendly layer over {@link #sdk()}. */
    default com.github.ozanaaslan.ts3jbridge.api.client.Servers servers() {
        return com.github.ozanaaslan.ts3jbridge.api.client.Servers.of(sdk());
    }

    /** Friends and blocked people. */
    default com.github.ozanaaslan.ts3jbridge.api.client.Contacts contacts() {
        return uniqueId -> com.github.ozanaaslan.ts3jbridge.api.client.Contacts.Relation.NONE;
    }

    /** A person by unique ID, also while offline. */
    default com.github.ozanaaslan.ts3jbridge.api.client.User user(String uniqueId) {
        return new com.github.ozanaaslan.ts3jbridge.api.client.User(this, uniqueId);
    }

    /** The person behind a client. */
    default com.github.ozanaaslan.ts3jbridge.api.client.User user(com.github.ozanaaslan.ts3jbridge.api.client.Client client) {
        return user(client.uniqueId());
    }

    /** Where {@link #printToTab} writes to. */
    enum MessageTarget {
        SERVER,
        CHANNEL
    }
}
