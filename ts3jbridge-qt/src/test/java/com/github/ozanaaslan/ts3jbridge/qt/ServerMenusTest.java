package com.github.ozanaaslan.ts3jbridge.qt;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

class ServerMenusTest {

    @Test
    void onlyWhatNeedsAServerIsSwitchedOff() {
        assertTrue(ServerMenus.needsServer(4, 8, "Ctrl+O"), "offline messages crash the client");
        assertTrue(ServerMenus.needsServer(0, 1, "Ctrl+D"));
        assertTrue(ServerMenus.needsServer(3, 0, "Ctrl+F1"));
        assertTrue(ServerMenus.needsServer(1, 0, ""));
        assertFalse(ServerMenus.needsServer(0, 0, "Ctrl+S"));
        assertFalse(ServerMenus.needsServer(1, 1, "Ctrl+B"));
        assertFalse(ServerMenus.needsServer(4, 0, "Ctrl+I"));
        assertFalse(ServerMenus.needsServer(4, 20, "Alt+P"));
        assertFalse(ServerMenus.needsServer(5, 0, ""), "Plugins");
    }
}
