package dev.tsjava.runtime.internal;

import dev.tsjava.api.TeamSpeak;
import dev.tsjava.api.sdk.Ts3Functions;

public final class TeamSpeakImpl implements TeamSpeak {

    private final Ts3Functions sdk = new Ts3FunctionsImpl();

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
