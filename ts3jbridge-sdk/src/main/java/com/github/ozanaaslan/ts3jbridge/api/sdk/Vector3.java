package com.github.ozanaaslan.ts3jbridge.api.sdk;

/** {@code TS3_VECTOR}: a position or direction for 3D sound. */
public record Vector3(float x, float y, float z) {

    public static final Vector3 ZERO = new Vector3(0, 0, 0);
}
