package com.github.ozanaaslan.ts3jbridge.api.ui;

/** Where embedded content goes relative to a {@link Section}. */
public enum Placement {
    /** Before the section (left of it or above it, depending on its container). */
    BEFORE,
    /** After the section (right of it or below it). */
    AFTER,
    /** As a new tab, for sections that are tab widgets ({@link Section#CHAT_TABS}, {@link Section#SERVER_TABS}); otherwise like {@link #AFTER}. */
    TAB
}
