package com.github.ozanaaslan.ts3jbridge.api.ui;

import java.util.List;

/**
 * One emission of a client signal.
 *
 * @param sender    the emitting object
 * @param signal    the signal's signature, e.g. {@code "serverStatusChanged(uint64,int)"}
 * @param arguments the arguments, converted as described in {@link ClientObject}
 */
public record SignalEvent(ClientObject sender, String signal, List<Object> arguments) {

    public Object arg(int index) {
        return arguments.get(index);
    }

    /** An argument as a {@code long} (numbers only), e.g. a server connection handler id. */
    public long longArg(int index) {
        return ((Number) arguments.get(index)).longValue();
    }

    public int intArg(int index) {
        return ((Number) arguments.get(index)).intValue();
    }

    public String stringArg(int index) {
        Object v = arguments.get(index);
        return v == null ? null : v.toString();
    }
}
