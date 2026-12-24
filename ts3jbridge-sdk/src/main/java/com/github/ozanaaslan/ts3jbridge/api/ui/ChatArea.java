package com.github.ozanaaslan.ts3jbridge.api.ui;

import com.github.ozanaaslan.ts3jbridge.api.event.Subscription;
import java.nio.file.Path;
import java.util.List;
import java.util.function.Consumer;
import java.util.function.Predicate;

/**
 * The chat at the bottom of the TeamSpeak window: its tabs, and the field where the user writes. A module can show a
 * page of its own in the place of the text, while the tabs, the field and the text below stay as they are.
 */
public interface ChatArea {

    enum Kind {
        PRIVATE,
        CHANNEL,
        SERVER
    }

    /**
     * A tab.
     *
     * @param server the connection ID
     * @param uniqueId of the other person in a private chat, otherwise empty
     */
    record Tab(long server, Kind kind, String uniqueId) {}

    /**
     * A local HTML file over the text of the chat, hidden until {@link Panel#setVisible}. One page for all tabs; what
     * it shows is up to the module (see {@link #onTab}). While it is visible, its right edge has no scroll bar of TeamSpeak.
     *
     * @throws UnsupportedOperationException if {@link Ui#hasBrowser()} is false
     */
    WebPanel cover(Path page);

    /** Gets the tab in front, now and whenever that changes. */
    Subscription onTab(Consumer<Tab> handler);

    /**
     * Gets the text when the user presses Enter, on TeamSpeak's UI thread. If the handler returns true, the field is
     * emptied and TeamSpeak sends nothing. Commands (with "/") never come here.
     */
    Subscription onSend(Predicate<String> handler);

    /**
     * Gets files that the user drops on the page, and files or a picture that they paste into the field (a picture as a
     * temporary PNG file). On TeamSpeak's UI thread; if the handler returns false, TeamSpeak does what it usually does.
     */
    Subscription onFiles(Predicate<List<Path>> handler);

    /** Writes into the field at the cursor, and puts the focus there. */
    void insert(String text);

    /**
     * Opens the tab of a private chat with this person, unless there is one. In the background it is marked like after a
     * new message, and the taskbar blinks if TeamSpeak is not in front.
     */
    void openPrivate(long server, int clientId, String uniqueId, String name, boolean front);

    /** A small button next to the tabs. Hidden while the text is empty. */
    UiAction button(String text, String toolTip, Runnable onClick);
}
