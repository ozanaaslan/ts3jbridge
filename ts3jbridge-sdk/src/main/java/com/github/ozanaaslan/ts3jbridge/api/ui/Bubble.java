package com.github.ozanaaslan.ts3jbridge.api.ui;

/** A small text next to somebody in the channel tree, see {@link Ui#bubble}. */
public interface Bubble {

    /** Shows this text; an empty one hides the bubble. Plain text, long texts are wrapped. */
    Bubble setText(String text);

    void remove();
}
