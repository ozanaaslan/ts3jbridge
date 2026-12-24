package com.github.ozanaaslan.ts3jbridge.api.event.client;

import com.github.ozanaaslan.ts3jbridge.api.client.Server;
import com.github.ozanaaslan.ts3jbridge.api.sdk.Ts3Errors;

/** A server tab lost or closed its connection. */
public final class ServerDisconnectedEvent extends ServerEvent {

    private final int errorCode;

    public ServerDisconnectedEvent(Server server, int errorCode) {
        super(server);
        this.errorCode = errorCode;
    }

    /** 0 if you disconnected yourself, otherwise the SDK error code. */
    public int errorCode() {
        return errorCode;
    }

    public String errorName() {
        return Ts3Errors.name(errorCode);
    }
}
