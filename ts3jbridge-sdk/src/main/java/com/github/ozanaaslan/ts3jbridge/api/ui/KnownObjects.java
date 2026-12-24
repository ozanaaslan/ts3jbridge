package com.github.ozanaaslan.ts3jbridge.api.ui;

/**
 * Names of client classes and signals found in TeamSpeak 3.6.2 that the plugin SDK does not
 * expose, for use with {@link ClientObjects}. Read the explorer in the module manager for
 * everything else. Argument types are given as the client declares them.
 */
public final class KnownObjects {

    private KnownObjects() {}

    /** The application. Slots: {@code showMainWindow()}; signal-like slots run on startup and quit. */
    public static final String APPLICATION = "TS3Application";

    /** The main window. Signals: {@link #SERVER_LOG_MESSAGE}, {@link #TRANSFER_COMPLETED}, {@code toTray()}, {@code fromTray()}. */
    public static final String MAIN_WINDOW = "MainWindow";

    /** Owns the server tabs. Signals: {@link #SERVER_STATUS_CHANGED}, {@link #CURRENT_SERVER_VIEW_CHANGED}, {@code closeServerView}. */
    public static final String SERVER_VIEW_MANAGER = "ServerViewManager";

    /** One server tab (channel tree, info panel, chat). */
    public static final String SERVER_VIEW = "ServerView";

    /** The chat area with its tabs. Signal: {@code fireContextMenu(uint64,QWidget*,bool,QString,QString)}. */
    public static final String CHAT_TAB_WIDGET = "ChatTabWidget";

    /** The chat input line. */
    public static final String CHAT_LINE_EDIT = "ChatLineEdit";

    /** Bookmarks. */
    public static final String BOOKMARKS_MANAGER = "BookmarksManager";

    /** Hotkey profiles. */
    public static final String HOTKEY_PROFILE_MANAGER = "HotKeyProfileManager";

    /** {@code serverStatusChanged(uint64 scHandlerID, int newStatus)} on {@link #SERVER_VIEW_MANAGER}. */
    public static final String SERVER_STATUS_CHANGED = "serverStatusChanged";

    /** {@code current_serverview_changed(ServerView*)} on {@link #SERVER_VIEW_MANAGER}: the user switched server tabs. */
    public static final String CURRENT_SERVER_VIEW_CHANGED = "current_serverview_changed";

    /** {@code serverLogMessage(uint64 scHandlerID, QString logMsg)} on {@link #MAIN_WINDOW}: every line of the server log tab. */
    public static final String SERVER_LOG_MESSAGE = "serverLogMessage";

    /** {@code transferCompleted(...)} on {@link #MAIN_WINDOW}: a file transfer finished. */
    public static final String TRANSFER_COMPLETED = "transferCompleted";
}
