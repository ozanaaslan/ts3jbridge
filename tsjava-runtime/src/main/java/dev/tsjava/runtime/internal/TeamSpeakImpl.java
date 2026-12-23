package dev.tsjava.runtime.internal;

import dev.tsjava.api.TeamSpeak;
import dev.tsjava.api.client.Contacts;
import dev.tsjava.api.client.Servers;
import dev.tsjava.api.event.EventBus;
import dev.tsjava.api.log.Logger;
import dev.tsjava.api.sdk.Ts3Functions;
import java.nio.file.Path;
import java.util.function.Supplier;

public final class TeamSpeakImpl implements TeamSpeak {

    private final Ts3Functions sdk = new Ts3FunctionsImpl();
    private volatile Servers servers = Servers.of(sdk);
    private volatile Contacts contacts = uniqueId -> Contacts.Relation.NONE;

    /** From now on, actions report the server's answers. */
    public void connect(EventBus events, Supplier<String> pluginId, Logger logger) {
        servers = Servers.of(sdk, events, pluginId, logger);
        contacts = new ContactsFile(() -> Path.of(sdk.getConfigPath(), "settings.db"), logger);
    }

    @Override
    public Contacts contacts() {
        return contacts;
    }

    @Override
    public Servers servers() {
        return servers;
    }

    @Override
    public void printToCurrentTab(String message) {
        NativeBridge.printToCurrentTab(message);
    }

    @Override
    public void printToTab(long connectionId, MessageTarget target, String message) {
        NativeBridge.print(connectionId, message, target == MessageTarget.CHANNEL ? 1 : 0);
    }

    @Override
    public long currentConnectionId() {
        return NativeBridge.currentConnectionId();
    }

    @Override
    public String clientLibVersion() {
        String v = NativeBridge.clientLibVersion();
        return v != null ? v : "unknown";
    }

    @Override
    public Ts3Functions sdk() {
        return sdk;
    }
}
