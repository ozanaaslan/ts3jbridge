package com.github.ozanaaslan.ts3jbridge.api.ui;

/**
 * Direct Qt access. {@code mainWindow} is an {@code io.qt.widgets.QMainWindow}
 * (QtJambi 5.15). Compile against {@code io.qtjambi:qtjambi} with scope
 * {@code provided}. Runs on TeamSpeak's UI thread; widgets you create are
 * not removed automatically, so clean them up in {@code onDisable}.
 */
@FunctionalInterface
public interface QtCallback {
    void run(Object mainWindow) throws Exception;
}
