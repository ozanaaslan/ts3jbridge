package com.github.ozanaaslan.ts3jbridge.api.ui;

import com.github.ozanaaslan.ts3jbridge.api.event.Subscription;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;

/**
 * The live objects of the TeamSpeak client, reached through Qt's meta-object system: find them by
 * class or object name, connect to their signals, call their slots and read or write their
 * properties, all by name. This reaches much of what the plugin SDK does not offer.
 *
 * <p>Names come from the client itself (see the object explorer in the module manager, or
 * {@link #describeClass}). They are not a stable API: a different client version may rename or
 * remove them. Signals and calls that do not exist fail with an exception, they never crash the
 * client. TeamSpeak 3.6.2 is the last TS3 release, so in practice the names stay put.
 *
 * <p><b>Threading.</b> Everything may be called from any thread; futures complete on TeamSpeak's
 * UI thread. Signal handlers also run on the UI thread, while the client is waiting: keep
 * them short and never block in them.
 */
public interface ClientObjects {

    /** All objects whose class, or one of its base classes, is {@code className}, e.g. {@code "ServerViewManager"}. */
    CompletableFuture<List<ClientObject>> ofClass(String className);

    /** The first object of {@code className}, if there is one. */
    default CompletableFuture<Optional<ClientObject>> first(String className) {
        return ofClass(className).thenApply(list -> list.stream().findFirst());
    }

    /** All objects with this {@code objectName}. */
    CompletableFuture<List<ClientObject>> named(String objectName);

    /** The application object ({@code TS3Application}). */
    CompletableFuture<ClientObject> application();

    /** The main window ({@code MainWindow}). */
    CompletableFuture<ClientObject> mainWindow();

    /** A snapshot of every object: the application, all top-level windows and their children. */
    CompletableFuture<ObjectNode> tree();

    /**
     * Connects {@code handler} to {@code signal} on every object of {@code className}, including
     * objects created later (they are picked up within about a second). {@code signal} is a name
     * ({@code "serverStatusChanged"}) or a full signature ({@code "serverStatusChanged(uint64,int)"}).
     */
    Subscription onSignal(String className, String signal, SignalHandler handler);

    /** Class, base classes, signals, slots and properties of a class that currently has a live object. */
    CompletableFuture<Optional<ClassInfo>> describeClass(String className);

    /**
     * Calls {@code handler} on the UI thread for every object of this class (or a subclass): those
     * that exist now, and later ones as they appear, e.g. {@code "QDialog"} for every dialog the
     * client opens. New objects are noticed when a window gets the focus and otherwise every few
     * seconds, so an object that lives only for a moment can be missed.
     */
    Subscription onObject(String className, java.util.function.Consumer<ClientObject> handler);

    /** {@link ClientObject#intercept} on every object of this class, also later ones (see {@link #onObject}). */
    Subscription intercept(String className, String eventType, EventInterceptor handler);

    /** {@link ClientObject#change} on every object of this class, also later ones (see {@link #onObject}). */
    Subscription change(String className, String property, Object value);
}
