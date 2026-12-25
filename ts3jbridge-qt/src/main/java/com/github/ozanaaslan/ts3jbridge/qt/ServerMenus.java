package com.github.ozanaaslan.ts3jbridge.qt;

import io.qt.core.QMetaObject;
import io.qt.gui.QKeySequence;
import io.qt.widgets.QAction;
import io.qt.widgets.QMainWindow;
import io.qt.widgets.QMenu;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Switches off the client's menu entries that need one of its own servers, for as long as a tab is in front that is none.
 * The client does not do that itself; "Offline Messages" even crashes it there. The entries have no object names and
 * their texts are translated, so they are found by menu and shortcut. Everything on the UI thread.
 */
final class ServerMenus {

    // Offline messages, bans, complaints, server log, recording
    private static final Set<String> SHORTCUTS = Set.of("Ctrl+O", "Ctrl+Shift+B", "Ctrl+Shift+C", "Ctrl+Shift+L", "Ctrl+Shift+R", "Ctrl+Shift+T");

    private final Map<QAction, Boolean> before = new LinkedHashMap<>();
    private final List<QMetaObject.Connection> watched = new ArrayList<>();

    /** Whether an entry needs a server. The menus are Connections, Bookmarks, Self, Permissions, Tools, in this order. */
    static boolean needsServer(int menu, int entry, String shortcut) {
        return switch (menu) {
            case 0 -> shortcut.equals("Ctrl+D");
            case 1 -> entry == 0;
            case 2, 3 -> true;
            case 4 -> shortcut.isEmpty() || SHORTCUTS.contains(shortcut);
            default -> false;
        };
    }

    void off(QMainWindow main) {
        Set<String> texts = new HashSet<>();
        Set<QAction> found = new java.util.LinkedHashSet<>();
        List<QAction> menus = main.menuBar().actions();
        boolean first = watched.isEmpty();
        for (int m = 0; m < Math.min(5, menus.size()); m++) {
            QMenu menu = menus.get(m).menu();
            if (first && menu != null) { // some are only filled when they open
                watched.add(menu.aboutToShow.connect(Slots.run(() -> {
                    off(main);
                    QtThread.later(0, menu, () -> { // after the client has filled it
                        if (!watched.isEmpty()) {
                            off(main);
                        }
                    });
                })));
            }
            int entry = 0;
            for (QAction a : menu == null ? List.<QAction>of() : menu.actions()) {
                if (a.isSeparator()) {
                    continue;
                }
                if (a.menu() == null && needsServer(m, entry, a.shortcut().toString(QKeySequence.SequenceFormat.PortableText))) {
                    texts.add(a.text());
                    found.add(a);
                }
                entry++;
            }
        }
        found.addAll(main.findChildren(QAction.class)); // also those of the toolbar
        for (QAction a : found) {
            if (!texts.contains(a.text()) || a.isSeparator() || before.containsKey(a)) {
                continue;
            }
            before.put(a, a.isEnabled());
            a.setEnabled(false);
            watched.add(a.changed.connect(Slots.run(() -> {
                if (before.containsKey(a) && a.isEnabled()) { // the client had another opinion in the meantime
                    before.put(a, true);
                    a.setEnabled(false);
                }
            })));
        }
    }

    /** Before the client looks at its new tab, so that it has the last word. */
    void on() {
        Map<QAction, Boolean> back = new LinkedHashMap<>(before);
        before.clear();
        watched.forEach(io.qt.core.QObject::disconnect);
        watched.clear();
        back.forEach((a, enabled) -> {
            if (QtUiProvider.alive(a)) {
                a.setEnabled(enabled);
            }
        });
    }
}
