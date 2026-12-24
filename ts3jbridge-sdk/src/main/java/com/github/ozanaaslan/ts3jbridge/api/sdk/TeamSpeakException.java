package com.github.ozanaaslan.ts3jbridge.api.sdk;

/** A TeamSpeak client function returned an error code. */
public class TeamSpeakException extends RuntimeException {

    private static final long serialVersionUID = 1L;

    private final int errorCode;
    private final String function;

    public TeamSpeakException(int errorCode, String function, String message) {
        super(function + " failed: " + Ts3Errors.name(errorCode) + (message == null || message.isEmpty() ? "" : " (" + message + ")"));
        this.errorCode = errorCode;
        this.function = function;
    }

    /** One of the {@link Ts3Errors} constants. */
    public int errorCode() {
        return errorCode;
    }

    public String errorName() {
        return Ts3Errors.name(errorCode);
    }

    /** The TS3Functions entry that failed. */
    public String function() {
        return function;
    }
}
