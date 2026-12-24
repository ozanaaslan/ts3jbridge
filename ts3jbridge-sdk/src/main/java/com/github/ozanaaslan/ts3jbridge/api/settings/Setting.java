package com.github.ozanaaslan.ts3jbridge.api.settings;

import java.util.function.Consumer;

/** One option of a module. The value is saved by itself. */
public interface Setting<T> {

    /** The current value. */
    T get();

    /** Changes it like the user would. */
    void set(T value);

    /** A sentence shown below the option in the module manager. */
    Setting<T> help(String text);

    /** Runs with the new value after a change, on the module's own thread. */
    Setting<T> onChange(Consumer<? super T> handler);
}
