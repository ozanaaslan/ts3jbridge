package com.github.ozanaaslan.ts3jbridge.api.sdk;

/** Implemented by every generated SDK enum. */
public interface NativeEnum {

    /** The numeric value in the C SDK. */
    int value();

    /** The constant's name in the C SDK headers, e.g. {@code STATUS_CONNECTED}. */
    String cName();
}
