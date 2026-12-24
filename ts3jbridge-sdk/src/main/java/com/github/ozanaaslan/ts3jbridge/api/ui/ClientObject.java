package com.github.ozanaaslan.ts3jbridge.api.ui;

import com.github.ozanaaslan.ts3jbridge.api.event.Subscription;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;

/**
 * Handle to one live object of the client (see {@link ClientObjects}). Name, class and class
 * information are captured when the handle is made; everything else goes to the live object
 * on TeamSpeak's UI thread. Once the client deletes the object, calls complete exceptionally
 * and {@link #isAlive()} is false.
 *
 * <p>Values: Java strings, numbers and booleans are converted to and from their Qt types; other
 * objects of the client come back as {@code ClientObject}s; any other Qt value is handed over
 * as the QtJambi object (usable with {@code Ui.withQt}).
 */
public interface ClientObject {

    /** Most derived class name, e.g. {@code "ServerViewManager"}. */
    String className();

    /** The object's {@code objectName} (often empty). */
    String objectName();

    /** The class and its base classes, most derived first. */
    List<String> classHierarchy();

    /** Signals, slots, other invokable methods and properties of the object's class. */
    ClassInfo classInfo();

    /** Whether the object's class is {@code className} or derives from it. */
    default boolean inherits(String className) {
        return classHierarchy().contains(className);
    }

    boolean isAlive();

    /** Calls a slot or invokable method by name or signature, e.g. {@code invoke("setVisible", true)}. Completes with the return value (or null). */
    CompletableFuture<Object> invoke(String method, Object... args);

    /** Reads a property, e.g. {@code property("windowTitle")}. Also reads dynamic properties. */
    CompletableFuture<Object> property(String name);

    /** Writes a property; completes with whether Qt accepted it. */
    CompletableFuture<Boolean> setProperty(String name, Object value);

    /** Connects {@code handler} to a signal of this object, by name or signature. Removed when the object or the module goes away. */
    Subscription on(String signal, SignalHandler handler);

    /**
     * Shows {@code handler} every event of one type before this object gets it, and lets it cancel the
     * event. Types are the names of {@code QEvent::Type}: {@code MouseButtonPress}, {@code KeyPress},
     * {@code Close}, {@code Show}, {@code ContextMenu}, ... Removed when the module stops.
     */
    Subscription intercept(String eventType, EventInterceptor handler);

    /**
     * Sets a property until the subscription ends or the module stops, then puts the old value back
     * (unless the client has set a new one itself), e.g. {@code change("visible", false)} or
     * {@code change("styleSheet", "color: red")}.
     */
    Subscription change(String property, Object value);

    /** What a list, table, tree or combo box shows (or an item model contains), up to 20,000 rows. */
    CompletableFuture<List<ItemRow>> items();

    /**
     * Selects the row with these first-column texts, from the top level down, and with
     * {@code activate} also double-clicks it. Completes with whether there is such a row.
     */
    CompletableFuture<Boolean> selectItem(boolean activate, String... path);

    /** Clicks a button, a menu entry (QAction) or the middle of any other element, without moving the mouse. */
    CompletableFuture<Void> click();

    /** Types text into the element. */
    CompletableFuture<Void> type(String text);

    /** Presses a key in the element, e.g. {@code "Return"} or {@code "Ctrl+A"}. Does not trigger menu shortcuts; click their action. */
    CompletableFuture<Void> press(String key);

    /** The direct children. */
    CompletableFuture<List<ClientObject>> children();

    CompletableFuture<Optional<ClientObject>> parent();

    /** Briefly outlines the object on screen if it is a visible widget (for finding things). */
    void highlight();
}
