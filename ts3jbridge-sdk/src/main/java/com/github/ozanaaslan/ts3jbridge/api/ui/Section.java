package com.github.ozanaaslan.ts3jbridge.api.ui;

/** Named parts of the TeamSpeak 3 main window. */
public enum Section {
    /** Main toolbar (Away, Mute, ...). Content is added as toolbar widgets. */
    TOOL_BAR(false),
    /** Status bar at the bottom. {@link Placement#BEFORE}: left side, otherwise right side. */
    STATUS_BAR(false),
    /** The whole chat area (tabs and input line), part of the main vertical splitter. */
    CHAT(false),
    /** The chat tab widget; {@link Placement#TAB} adds a tab next to Server/Channel chat. */
    CHAT_TABS(false),
    /** The chat input line. */
    CHAT_INPUT(false),
    /**
     * The area with the server tabs (channel tree and info panel), part of the main vertical splitter.
     * {@link Placement#TAB} adds a tab next to the servers. While it is in front, no server is the current one.
     */
    SERVER_TABS(false),
    /** The channel tree of each server tab. */
    CHANNEL_TREE(true),
    /** The info panel of each server tab (right of the channel tree). */
    INFO_PANEL(true);

    private final boolean perServerTab;

    Section(boolean perServerTab) {
        this.perServerTab = perServerTab;
    }

    /** Whether the section exists once per server tab (content is created for every tab). */
    public boolean perServerTab() {
        return perServerTab;
    }
}
