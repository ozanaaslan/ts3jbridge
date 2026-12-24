package com.github.ozanaaslan.ts3jbridge.runtime.internal;

import com.github.ozanaaslan.ts3jbridge.api.event.Event;
import com.github.ozanaaslan.ts3jbridge.api.event.sdk.UserLoggingMessageEvent;
import com.github.ozanaaslan.ts3jbridge.runtime.Bootstrap;
import com.github.ozanaaslan.ts3jbridge.runtime.BridgeRuntime;
import com.github.ozanaaslan.ts3jbridge.runtime.event.EventBusImpl;
import java.util.Map;

/**
 * Hand-written TeamSpeak -> Java entry points (commands) and the shared
 * dispatch used by the generated {@link NativeEvents}. Nothing may throw back
 * into native code.
 */
public final class NativeCallbacks {

    private static final boolean[] gateState = new boolean[512];

    private NativeCallbacks() {}

    /** @return true if the command was handled */
    public static boolean processCommand(long connectionId, byte[] command) {
        BridgeRuntime rt = Bootstrap.runtime();
        if (rt == null) {
            return false;
        }
        try {
            return rt.commands().handle(connectionId, NativeBridge.string(command));
        } catch (Throwable t) {
            rt.logger().error("Command failed: {}", NativeBridge.string(command), t);
            return true;
        }
    }

    /** Menu entries of the modules, see {@code HookRegistry#readMenus}; null if there are none. */
    public static byte[] menuItems(byte[] pluginId) {
        return hook("Plugin menus", rt -> rt.hooks().readMenus(NativeBridge.string(pluginId)));
    }

    /** Hotkeys of the modules, see {@code HookRegistry#readHotkeys}; null if there are none. */
    public static byte[] hotkeys() {
        return hook("Hotkeys", rt -> rt.hooks().readHotkeys());
    }

    /** Text for the info panel, or null. */
    public static byte[] infoData(long connectionId, long itemId, int type) {
        return hook("Info panel", rt -> rt.hooks().infoText(connectionId, itemId, type));
    }

    private static byte[] hook(String what, java.util.function.Function<BridgeRuntime, String> read) {
        BridgeRuntime rt = Bootstrap.runtime();
        if (rt == null) {
            return null;
        }
        try {
            String s = read.apply(rt);
            return s == null || s.isEmpty() ? null : s.getBytes(java.nio.charset.StandardCharsets.UTF_8);
        } catch (Throwable t) {
            rt.logger().error("{} failed", what, t);
            return null;
        }
    }

    /** Posts an event from a native callback and returns it (for cancellation and in/out values). */
    static <T extends Event> T post(T event) {
        BridgeRuntime rt = Bootstrap.runtime();
        if (rt == null || isOwnLogLine(event)) {
            return event;
        }
        try {
            rt.eventBus().post(event);
        } catch (Throwable t) {
            rt.logger().error("Dispatching {} failed", event.eventName(), t);
        }
        return event;
    }

    /** Our own log lines must not come back as events (a handler that logs would loop). */
    private static boolean isOwnLogLine(Event event) {
        return event instanceof UserLoggingMessageEvent log && log.logChannel() != null && log.logChannel().startsWith("ts3jbridge");
    }

    /**
     * Turns opt-in native callbacks on or off depending on whether any
     * handler listens for them. Called whenever handlers change.
     */
    public static synchronized void updateGates(EventBusImpl bus) {
        for (Map.Entry<Class<? extends Event>, Integer> gate : NativeEvents.GATED.entrySet()) {
            int index = gate.getValue();
            boolean enabled = bus.hasOptInHandler(gate.getKey());
            if (gateState[index] != enabled) {
                try {
                    NativeBridge.setGate(index, enabled);
                    gateState[index] = enabled;
                } catch (LinkageError e) {
                    return; // natives not bound (shutting down / tests)
                }
            }
        }
    }
}
