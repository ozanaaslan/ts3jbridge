package com.github.ozanaaslan.ts3jbridge.runtime.hook;

import com.github.ozanaaslan.ts3jbridge.api.TeamSpeak;
import com.github.ozanaaslan.ts3jbridge.api.client.Channel;
import com.github.ozanaaslan.ts3jbridge.api.client.Client;
import com.github.ozanaaslan.ts3jbridge.api.client.Server;
import com.github.ozanaaslan.ts3jbridge.api.event.EventBus;
import com.github.ozanaaslan.ts3jbridge.api.event.Subscription;
import com.github.ozanaaslan.ts3jbridge.api.event.sdk.HotkeyEvent;
import com.github.ozanaaslan.ts3jbridge.api.event.sdk.MenuItemEvent;
import com.github.ozanaaslan.ts3jbridge.api.hook.Hooks;
import com.github.ozanaaslan.ts3jbridge.api.log.Logger;
import com.github.ozanaaslan.ts3jbridge.api.sdk.TeamSpeakException;
import com.github.ozanaaslan.ts3jbridge.api.sdk.Ts3Errors;
import com.github.ozanaaslan.ts3jbridge.api.sdk.PluginItemType;
import com.github.ozanaaslan.ts3jbridge.api.sdk.PluginMenuType;
import java.nio.charset.StandardCharsets;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.Consumer;
import java.util.function.Function;

/**
 * Everything modules registered through {@link Hooks}. TeamSpeak reads menus and hotkeys once
 * (ts3plugin_initMenus / initHotkeys, right after the plugin started and the modules are enabled);
 * a slot it has seen stays for this session and is only switched on and off.
 */
public final class HookRegistry {

    /** Menu IDs below this belong to the runtime's own entries (native/src/plugin.cpp). */
    static final int FIRST_MENU_ID = 1000;
    /** PLUGIN_MENU_BUFSZ and PLUGIN_HOTKEY_BUFSZ without the terminating zero. */
    private static final int MAX_BYTES = 127;

    private static final class Slot {
        final int id;
        final String line;
        boolean exposed;
        Handler handler; // null while its module is stopped

        Slot(int id, String line) {
            this.id = id;
            this.line = line;
        }
    }

    private record Handler(String owner, Logger logger, String what, Consumer<Object[]> action) {
        void run(Object... args) {
            try {
                action.accept(args);
            } catch (Throwable t) {
                logger.error("{} failed", what, t);
            }
        }
    }

    private record Info(String owner, Logger logger, PluginItemType type, Function<Object, String> text) {}

    private final TeamSpeak teamSpeak;
    private final Map<String, Slot> menus = new LinkedHashMap<>(); // guarded by this
    private final Map<String, Slot> hotkeys = new LinkedHashMap<>(); // guarded by this
    private final List<Info> infos = new CopyOnWriteArrayList<>();
    private int nextId = FIRST_MENU_ID;
    private String pluginId;
    private boolean menusRead;
    private boolean hotkeysRead;
    private boolean closed;

    public HookRegistry(TeamSpeak teamSpeak, EventBus bus) {
        this.teamSpeak = teamSpeak;
        bus.subscribe(MenuItemEvent.class, this::onMenu);
        bus.subscribe(HotkeyEvent.class, this::onHotkey);
    }

    // ---- called by TeamSpeak ---------------------------------------------------

    /** Lines "type TAB id TAB text" of all entries registered so far. */
    public synchronized String readMenus(String pluginId) {
        this.pluginId = pluginId;
        menusRead = true;
        return read(menus);
    }

    /** The ID TeamSpeak gave this plugin, null until it asked for the menus. */
    public synchronized String pluginId() {
        return pluginId;
    }

    /** Lines "keyword TAB description". */
    public synchronized String readHotkeys() {
        hotkeysRead = true;
        return read(hotkeys);
    }

    private static String read(Map<String, Slot> slots) {
        StringBuilder sb = new StringBuilder();
        for (Slot s : slots.values()) {
            if (s.handler != null) {
                s.exposed = true;
                sb.append(s.line).append('\n');
            }
        }
        return sb.toString();
    }

    /** Text for the info panel, or null. */
    public String infoText(long connectionId, long itemId, int type) {
        PluginItemType itemType = PluginItemType.fromNative(type);
        StringBuilder sb = new StringBuilder();
        for (Info info : infos) {
            if (info.type != itemType) {
                continue;
            }
            Server server = teamSpeak.servers().get(connectionId);
            Object item = switch (info.type) {
                case SERVER -> server;
                case CHANNEL -> server.channel(itemId);
                case CLIENT -> server.client((int) itemId);
            };
            try {
                String text = info.text.apply(item);
                if (text != null && !text.isEmpty()) {
                    sb.append(sb.isEmpty() ? "" : "\n").append(text);
                }
            } catch (Throwable t) {
                if (t instanceof TeamSpeakException e && e.errorCode() == Ts3Errors.ERROR_not_connected) {
                    info.logger.debug("No info text, the connection was just closed"); // TeamSpeak still asks once
                } else {
                    info.logger.error("Info text failed", t);
                }
            }
        }
        return sb.isEmpty() ? null : sb.toString();
    }

    private void onMenu(MenuItemEvent e) {
        Handler handler = null;
        synchronized (this) {
            for (Slot s : menus.values()) {
                if (s.id == e.menuItemID()) {
                    handler = s.handler;
                }
            }
        }
        if (handler != null) {
            Server server = teamSpeak.servers().get(e.connectionId());
            handler.run(e.type() == PluginMenuType.CLIENT ? server.client((int) e.selectedItemID()) : server.channel(e.selectedItemID()));
        }
    }

    private void onHotkey(HotkeyEvent e) {
        Handler handler;
        synchronized (this) {
            Slot s = hotkeys.get(e.keyword());
            handler = s == null ? null : s.handler;
        }
        if (handler != null) {
            handler.run();
        }
    }

    // ---- registration ------------------------------------------------------------

    public Hooks forOwner(String owner, Logger logger) {
        return new OwnedHooks(owner, logger);
    }

    public synchronized void removeOwner(String owner) {
        infos.removeIf(i -> i.owner.equals(owner));
        for (Slot s : menus.values()) {
            if (s.handler != null && s.handler.owner.equals(owner)) {
                s.handler = null;
                showMenu(s, false);
            }
        }
        for (Slot s : hotkeys.values()) {
            if (s.handler != null && s.handler.owner.equals(owner)) {
                s.handler = null;
            }
        }
    }

    /** The plugin is stopping: no more calls into TeamSpeak's menus. */
    public synchronized void close() {
        closed = true;
    }

    private synchronized Subscription addMenu(PluginMenuType type, String text, Handler handler) {
        String label = clean(text);
        String key = type + "|" + handler.owner + "|" + label;
        Slot slot = menus.computeIfAbsent(key, k -> {
            int id = nextId++;
            return new Slot(id, type.value() + "\t" + id + "\t" + label);
        });
        claim(slot, handler, menusRead);
        showMenu(slot, true);
        return () -> release(slot, handler);
    }

    private synchronized Subscription addHotkey(String id, String description, Handler handler) {
        if (!id.matches("[A-Za-z0-9._-]+")) {
            throw new IllegalArgumentException("Hotkey id may only contain letters, digits and . _ - : " + id);
        }
        String keyword = handler.owner + "." + id;
        if (keyword.length() > MAX_BYTES) {
            throw new IllegalArgumentException("Hotkey id too long: " + id);
        }
        Slot slot = hotkeys.computeIfAbsent(keyword, k -> new Slot(0, k + "\t" + clean(description)));
        claim(slot, handler, hotkeysRead);
        return () -> release(slot, handler);
    }

    private static void claim(Slot slot, Handler handler, boolean alreadyRead) {
        if (slot.handler != null) {
            throw new IllegalStateException(handler.what + " is already registered");
        }
        slot.handler = handler;
        if (alreadyRead && !slot.exposed) {
            handler.logger.info("{} appears after the next start of TeamSpeak", handler.what);
        }
    }

    private synchronized void release(Slot slot, Handler handler) {
        if (slot.handler == handler) {
            slot.handler = null;
            showMenu(slot, false);
        }
    }

    private void showMenu(Slot slot, boolean enabled) {
        if (slot.id != 0 && slot.exposed && !closed) {
            try {
                teamSpeak.sdk().setPluginMenuEnabled(pluginId, slot.id, enabled ? 1 : 0);
            } catch (RuntimeException e) {
                // cosmetic: a click on an entry without a handler does nothing
            }
        }
    }

    /** One line, at most {@link #MAX_BYTES} bytes of UTF-8, never cutting a character in half. */
    static String clean(String text) {
        String line = Objects.requireNonNull(text, "text").replaceAll("\\p{Cntrl}+", " ").trim();
        if (line.isEmpty()) {
            throw new IllegalArgumentException("text is empty");
        }
        while (line.getBytes(StandardCharsets.UTF_8).length > MAX_BYTES) {
            line = line.substring(0, line.offsetByCodePoints(line.length(), -1));
        }
        return line;
    }

    private final class OwnedHooks implements Hooks {
        private final String owner;
        private final Logger logger;

        OwnedHooks(String owner, Logger logger) {
            this.owner = owner;
            this.logger = logger;
        }

        @Override
        public Subscription clientMenu(String text, Consumer<Client> onClick) {
            Objects.requireNonNull(onClick);
            return addMenu(PluginMenuType.CLIENT, text, new Handler(owner, logger, "Client menu entry '" + text + "'", a -> onClick.accept((Client) a[0])));
        }

        @Override
        public Subscription channelMenu(String text, Consumer<Channel> onClick) {
            Objects.requireNonNull(onClick);
            return addMenu(PluginMenuType.CHANNEL, text, new Handler(owner, logger, "Channel menu entry '" + text + "'", a -> onClick.accept((Channel) a[0])));
        }

        @Override
        public Subscription hotkey(String id, String description, Runnable action) {
            Objects.requireNonNull(action);
            return addHotkey(id, description, new Handler(owner, logger, "Hotkey '" + id + "'", a -> action.run()));
        }

        @Override
        public Subscription clientInfo(Function<Client, String> text) {
            return info(PluginItemType.CLIENT, o -> text.apply((Client) o));
        }

        @Override
        public Subscription channelInfo(Function<Channel, String> text) {
            return info(PluginItemType.CHANNEL, o -> text.apply((Channel) o));
        }

        @Override
        public Subscription serverInfo(Function<Server, String> text) {
            return info(PluginItemType.SERVER, o -> text.apply((Server) o));
        }

        private Subscription info(PluginItemType type, Function<Object, String> text) {
            Info info = new Info(owner, logger, type, text);
            infos.add(info);
            return () -> infos.remove(info);
        }
    }
}
