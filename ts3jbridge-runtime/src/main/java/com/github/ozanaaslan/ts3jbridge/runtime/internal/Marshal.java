package com.github.ozanaaslan.ts3jbridge.runtime.internal;

import com.github.ozanaaslan.ts3jbridge.api.sdk.NativeEnum;
import com.github.ozanaaslan.ts3jbridge.api.sdk.Vector3;
import java.lang.reflect.Array;
import java.nio.charset.StandardCharsets;

/** Conversions used by the generated {@link Ts3FunctionsImpl}. */
final class Marshal {

    private Marshal() {}

    static byte[] utf8(String s) {
        return s == null ? null : s.getBytes(StandardCharsets.UTF_8);
    }

    static byte[][] utf8(String[] values) {
        if (values == null) {
            return null;
        }
        byte[][] out = new byte[values.length][];
        for (int i = 0; i < values.length; i++) {
            out[i] = utf8(values[i] == null ? "" : values[i]);
        }
        return out;
    }

    static String string(byte[] utf8) {
        return utf8 == null ? null : new String(utf8, StandardCharsets.UTF_8);
    }

    static String[] strings(byte[][] values) {
        if (values == null) {
            return null;
        }
        String[] out = new String[values.length];
        for (int i = 0; i < values.length; i++) {
            out[i] = string(values[i]);
        }
        return out;
    }

    static String[][] stringPairs(byte[][][] values) {
        if (values == null) {
            return null;
        }
        String[][] out = new String[values.length][];
        for (int i = 0; i < values.length; i++) {
            out[i] = strings(values[i]);
        }
        return out;
    }

    static int value(NativeEnum e) {
        if (e == null) {
            throw new NullPointerException("enum argument must not be null");
        }
        return e.value();
    }

    static float[] vector(Vector3 v) {
        return v == null ? null : new float[] {v.x(), v.y(), v.z()};
    }

    /** Arrays passed together with one arraySize must have equal lengths. */
    static void requireSameLength(String function, Object... arrays) {
        int length = -1;
        for (Object a : arrays) {
            if (a == null) {
                throw new NullPointerException(function + ": arrays must not be null");
            }
            int l = Array.getLength(a);
            if (length >= 0 && l != length) {
                throw new IllegalArgumentException(function + ": all arrays must have the same length");
            }
            length = l;
        }
    }
}
