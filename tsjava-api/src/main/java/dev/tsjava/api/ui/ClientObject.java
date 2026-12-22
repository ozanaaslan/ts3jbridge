package dev.tsjava.api.ui;

import dev.tsjava.api.event.Subscription;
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

    /** The direct children. */
    CompletableFuture<List<ClientObject>> children();

    CompletableFuture<Optional<ClientObject>> parent();

    /** Briefly outlines the object on screen if it is a visible widget (for finding things). */
    void highlight();
}
