package com.github.ozanaaslan.ts3jbridge.runtime.internal;

import java.nio.charset.StandardCharsets;

/**
 * Java -> TeamSpeak calls. The native methods are bound with RegisterNatives
 * by the plugin (native/src/natives.cpp); names and signatures must match.
 * Strings cross the boundary as UTF-8 byte arrays.
 */
public final class NativeBridge {

    private NativeBridge() {}

    // ---- native -------------------------------------------------------

    private static native void logMessage(byte[] message, int severity, byte[] channel, long logId);

    private static native void printMessageToCurrentTab(byte[] message);

    private static native void printMessage(long serverConnectionHandlerId, byte[] message, int target);

    private static native long getCurrentServerConnectionHandlerID();

    private static native byte[] getClientLibVersion();

    private static native void setEventGate(int callbackIndex, boolean enabled);

    // ---- wrappers -----------------------------------------------------

    /** Severity values of the TeamSpeak LogLevel enum. */
    public static final int LOG_ERROR = 1;
    public static final int LOG_WARNING = 2;
    public static final int LOG_DEBUG = 3;
    public static final int LOG_INFO = 4;

    public static void log(String message, int severity, String channel) {
        logMessage(utf8(message), severity, utf8(channel), 0);
    }

    public static void printToCurrentTab(String message) {
        printMessageToCurrentTab(utf8(message));
    }

    public static void print(long connectionId, String message, int target) {
        printMessage(connectionId, utf8(message), target);
    }

    public static long currentConnectionId() {
        return getCurrentServerConnectionHandlerID();
    }

    public static String clientLibVersion() {
        return string(getClientLibVersion());
    }

    /** Enables or disables an opt-in native callback. */
    public static void setGate(int callbackIndex, boolean enabled) {
        setEventGate(callbackIndex, enabled);
    }

    static byte[] utf8(String s) {
        return (s == null ? "" : s).getBytes(StandardCharsets.UTF_8);
    }

    public static String string(byte[] utf8) {
        return utf8 == null ? null : new String(utf8, StandardCharsets.UTF_8);
    }
}
