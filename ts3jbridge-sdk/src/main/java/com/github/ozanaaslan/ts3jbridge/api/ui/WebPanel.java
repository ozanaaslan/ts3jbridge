package com.github.ozanaaslan.ts3jbridge.api.ui;

import java.util.function.Consumer;

/**
 * A local web page inside TeamSpeak, shown by the browser that comes with the client. That one is of 2020
 * (Chromium 83), so newer JavaScript has to be translated for it.
 *
 * <p>The page talks to the module with {@code ts3jbridge.send(text)} and gets its messages with
 * {@code ts3jbridge.onMessage = text => ...}. It cannot leave its own files: links and other addresses are blocked.
 * Nothing that strangers sent should reach the page as HTML or script.
 *
 * <p>On Linux {@code postMessage} would crash the client's browser. There the bridge replaces it for windows and
 * {@code MessageChannel}, and passes the data itself instead of a copy. Web workers do not work there.
 */
public interface WebPanel extends Panel {

    /** Sends text to the page. What is sent before the page is ready arrives when it is. */
    WebPanel send(String text);

    /** Gets what the page sends, in order, on a thread of its own. Set it right after creating the panel. */
    WebPanel onMessage(Consumer<String> handler);
}
