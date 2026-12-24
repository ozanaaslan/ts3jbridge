package com.github.ozanaaslan.ts3jbridge.api.store;

import java.util.List;
import java.util.Set;

/**
 * Values that survive a restart, in {@code store.json} in the module's folder. Every {@code set} saves
 * right away, so do not use it many times per second. Any thread may use it.
 */
public interface Store {

    /** The saved text, or {@code fallback} if there is none. The other {@code get} methods work the same way. */
    String get(String key, String fallback);

    int get(String key, int fallback);

    double get(String key, double fallback);

    boolean get(String key, boolean fallback);

    /** A list of texts. */
    List<String> get(String key, List<String> fallback);

    /** Saves a text, number, boolean, or a list or map of those. */
    void set(String key, Object value);

    void remove(String key);

    Set<String> keys();
}
