package com.github.ozanaaslan.ts3jbridge.api.ui;

import com.github.ozanaaslan.ts3jbridge.api.event.Subscription;

/** A built-in action of the TeamSpeak client (a menu entry such as Connect or Away). */
public interface ClientAction {

    /** Runs the action as if the user had clicked it. */
    void trigger();

    /** Called on TeamSpeak's UI thread whenever the action runs (by the user, a shortcut or {@link #trigger()}). */
    Subscription onTriggered(Runnable listener);
}
