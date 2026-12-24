package com.github.ozanaaslan.ts3jbridge.api.ui;

/**
 * Something about to happen to one object of the client: a mouse press, a key, a window closing...
 * {@link #cancel()} keeps the client from ever seeing it. The values are a snapshot.
 */
public final class InterceptedEvent {

    private final ClientObject target;
    private final String type;
    private final int x;
    private final int y;
    private final String button;
    private final String key;
    private final String text;
    private boolean cancelled;

    public InterceptedEvent(ClientObject target, String type, int x, int y, String button, String key, String text) {
        this.target = target;
        this.type = type;
        this.x = x;
        this.y = y;
        this.button = button;
        this.key = key;
        this.text = text;
    }

    /** The object the event is meant for. */
    public ClientObject target() {
        return target;
    }

    /** Name of the Qt event type, e.g. {@code "MouseButtonPress"}. */
    public String type() {
        return type;
    }

    /** Mouse position inside the object; 0 for other events. */
    public int x() {
        return x;
    }

    public int y() {
        return y;
    }

    /** {@code "LeftButton"}, {@code "RightButton"}, ...; empty for other events. */
    public String button() {
        return button;
    }

    /** The key with its modifiers, e.g. {@code "Ctrl+F"}; empty for other events and in password fields. */
    public String key() {
        return key;
    }

    /** The text the key types; empty for other events and in password fields. */
    public String text() {
        return text;
    }

    /** The client does not get this event. */
    public void cancel() {
        cancelled = true;
    }

    public boolean isCancelled() {
        return cancelled;
    }
}
