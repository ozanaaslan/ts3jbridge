package com.github.ozanaaslan.ts3jbridge.runtime.widget;

import com.github.ozanaaslan.ts3jbridge.api.TeamSpeak;
import com.github.ozanaaslan.ts3jbridge.api.client.Server;
import com.github.ozanaaslan.ts3jbridge.api.event.EventBus;
import com.github.ozanaaslan.ts3jbridge.api.event.client.ClientJoinedEvent;
import com.github.ozanaaslan.ts3jbridge.api.event.client.ClientLeftEvent;
import com.github.ozanaaslan.ts3jbridge.api.event.client.ClientMovedEvent;
import com.github.ozanaaslan.ts3jbridge.api.event.client.ServerConnectedEvent;
import com.github.ozanaaslan.ts3jbridge.api.event.client.ServerDisconnectedEvent;
import com.github.ozanaaslan.ts3jbridge.api.event.sdk.CurrentServerConnectionChangedEvent;
import com.github.ozanaaslan.ts3jbridge.api.log.Logger;
import com.github.ozanaaslan.ts3jbridge.api.widget.Element;
import com.github.ozanaaslan.ts3jbridge.api.widget.Widget;
import com.github.ozanaaslan.ts3jbridge.api.widget.WidgetContent;
import com.github.ozanaaslan.ts3jbridge.api.widget.Widgets;
import com.github.ozanaaslan.ts3jbridge.runtime.widget.Grid.Cell;
import java.io.IOException;
import java.io.Reader;
import java.io.Writer;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Properties;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.ScheduledThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * All widgets of all modules, what they show at the moment, and where the user put them. The Qt
 * layer draws this ({@link #onChange}); it knows nothing about modules. Thread-safe.
 */
public final class WidgetRegistry {

    private static final String ABOVE = "above-info";

    /** One widget. */
    public final class Slot implements Widget {
        private final Owner owner;
        private final String key;
        private final String title;
        private final WidgetContent content;
        private final AtomicBoolean waiting = new AtomicBoolean();
        private volatile Element shown = Element.small("…");
        private volatile boolean removed;
        private String lastError; // widget thread
        private ScheduledFuture<?> timer; // guarded by this

        private Slot(Owner owner, String key, String title, WidgetContent content) {
            this.owner = owner;
            this.key = key;
            this.title = title;
            this.content = content;
        }

        /** {@code <module>/<id>}. */
        public String key() {
            return key;
        }

        public String title() {
            return title;
        }

        public Element shown() {
            return shown;
        }

        /** Runs a handler of this widget on its module's widget thread, then draws the widget again. */
        public void perform(Runnable handler) {
            owner.run(() -> {
                if (removed) {
                    return;
                }
                try {
                    handler.run();
                } catch (Throwable t) {
                    owner.logger.error("Widget '{}': handler failed", title, t);
                }
                render();
            });
        }

        @Override
        public void update() {
            if (waiting.compareAndSet(false, true)) {
                owner.run(() -> {
                    waiting.set(false);
                    render();
                });
            }
        }

        private void render() {
            if (removed) {
                return;
            }
            Element next;
            try {
                next = content.show(currentServer());
                if (next == null) {
                    next = Element.column();
                }
                lastError = null;
            } catch (Throwable t) {
                if (removed) {
                    return; // interrupted because the module stops
                }
                String error = t.getMessage() == null ? t.toString() : t.getMessage();
                if (!error.equals(lastError)) {
                    lastError = error;
                    owner.logger.error("Widget '{}' could not be drawn", title, t);
                }
                next = Element.small("Error: " + error);
            }
            shown = next;
            changed();
        }

        @Override
        public synchronized Widget updateEvery(double seconds) {
            if (timer != null) {
                timer.cancel(false);
                timer = null;
            }
            if (seconds > 0 && !removed) {
                long ms = Math.max(200, Math.round(seconds * 1000));
                timer = owner.thread.scheduleWithFixedDelay(this::update, ms, ms, TimeUnit.MILLISECONDS);
            }
            return this;
        }

        @Override
        public void remove() {
            updateEvery(0);
            removed = true;
            if (slots.remove(key, this)) {
                changed();
            }
        }
    }

    private final class Owner implements Widgets {
        private final String id;
        private final Logger logger;
        private final ScheduledThreadPoolExecutor thread;

        Owner(String id, Logger logger) {
            this.id = id;
            this.logger = logger;
            this.thread = new ScheduledThreadPoolExecutor(1, r -> {
                Thread t = new Thread(r, "widgets:" + id);
                t.setDaemon(true);
                return t;
            });
            thread.setRemoveOnCancelPolicy(true);
        }

        void run(Runnable r) {
            try {
                thread.execute(r);
            } catch (RejectedExecutionException e) {
                // the module was stopped
            }
        }

        @Override
        public Widget add(String widgetId, String title, WidgetContent content) {
            if (!widgetId.matches("[A-Za-z0-9._-]{1,64}")) {
                throw new IllegalArgumentException("Invalid widget id '" + widgetId + "' (letters, digits, . _ -)");
            }
            Slot slot = new Slot(this, id + "/" + widgetId, title, content);
            if (slots.putIfAbsent(slot.key, slot) != null) {
                throw new IllegalStateException("There is already a widget '" + widgetId + "'");
            }
            slot.update();
            return slot;
        }
    }

    private final TeamSpeak teamSpeak;
    private final Path file;
    private final Logger logger;
    private final Map<String, Slot> slots = new ConcurrentHashMap<>();
    private final Map<String, Owner> owners = new ConcurrentHashMap<>();
    private final List<Runnable> listeners = new CopyOnWriteArrayList<>();
    private final Properties saved = new Properties(); // guarded by itself

    public WidgetRegistry(TeamSpeak teamSpeak, EventBus events, Path file, Logger logger) {
        this.teamSpeak = teamSpeak;
        this.file = file;
        this.logger = logger;
        if (Files.exists(file)) {
            try (Reader in = Files.newBufferedReader(file)) {
                saved.load(in);
            } catch (IOException | IllegalArgumentException e) {
                logger.warn("Could not read {}: {}", file, e.getMessage());
            }
        }
        for (var type : List.of(CurrentServerConnectionChangedEvent.class, ServerConnectedEvent.class, ServerDisconnectedEvent.class,
                ClientJoinedEvent.class, ClientLeftEvent.class, ClientMovedEvent.class)) {
            events.subscribe(type, e -> updateAll());
        }
    }

    private Server currentServer() {
        return teamSpeak.servers().current().filter(Server::isConnected).orElse(null);
    }

    public Widgets forOwner(String id, Logger ownerLogger) {
        return new Widgets() {
            // The thread is only started for modules that have widgets.
            @Override
            public Widget add(String widgetId, String title, WidgetContent content) {
                return owners.computeIfAbsent(id, k -> new Owner(k, ownerLogger)).add(widgetId, title, content);
            }
        };
    }

    public void removeOwner(String id) {
        Owner owner = owners.remove(id);
        if (owner != null) {
            slots.values().stream().filter(s -> s.owner == owner).toList().forEach(Slot::remove);
            owner.thread.shutdownNow();
        }
    }

    public void updateAll() {
        slots.values().forEach(Slot::update);
    }

    /** {@code listener} is called on any thread after widgets were added, removed, drawn or moved. */
    public void onChange(Runnable listener) {
        listeners.add(listener);
    }

    private void changed() {
        listeners.forEach(Runnable::run);
    }

    // ---- placement ------------------------------------------------------------------------

    /** All widgets, hidden ones too, by title. */
    public List<Slot> all() {
        List<Slot> list = new ArrayList<>(slots.values());
        list.sort(java.util.Comparator.comparing((Slot s) -> s.title.toLowerCase(java.util.Locale.ROOT)).thenComparing(s -> s.key));
        return list;
    }

    /** The widgets to show and the cells the user chose; new ones come last, over the full width. */
    public Map<Slot, Cell> visible() {
        Map<Slot, Cell> out = new LinkedHashMap<>();
        int next = 1_000_000;
        for (Slot s : all()) {
            if (!isHidden(s)) {
                Cell cell = cell(s.key);
                out.put(s, cell != null ? cell : new Cell(0, next++, Grid.COLUMNS, 0));
            }
        }
        return out;
    }

    private Cell cell(String key) {
        String value;
        synchronized (saved) {
            value = saved.getProperty(key);
        }
        if (value == null) {
            return null;
        }
        try {
            String[] p = value.split(",");
            return new Cell(Integer.parseInt(p[0]), Integer.parseInt(p[1]), Integer.parseInt(p[2]), Integer.parseInt(p[3]));
        } catch (RuntimeException e) {
            return null; // edited by hand: place it as new
        }
    }

    public void place(Map<String, Cell> cells) {
        synchronized (saved) {
            cells.forEach((key, c) -> saved.setProperty(key, c.column() + "," + c.row() + "," + c.width() + "," + c.height()));
        }
        save();
        changed();
    }

    public boolean isHidden(Slot s) {
        synchronized (saved) {
            return Boolean.parseBoolean(saved.getProperty(s.key + "#hidden"));
        }
    }

    public void setHidden(Slot s, boolean hidden) {
        synchronized (saved) {
            if (hidden) {
                saved.setProperty(s.key + "#hidden", "true");
            } else {
                saved.remove(s.key + "#hidden");
            }
        }
        save();
        changed();
    }

    /** Whether the widgets are above TeamSpeak's own info text instead of below. */
    public boolean isAbove() {
        synchronized (saved) {
            return Boolean.parseBoolean(saved.getProperty(ABOVE));
        }
    }

    public void setAbove(boolean above) {
        synchronized (saved) {
            saved.setProperty(ABOVE, String.valueOf(above));
        }
        save();
        changed();
    }

    /** Forgets positions, sizes and hidden marks of the widgets that exist now. */
    public void resetPlacement() {
        synchronized (saved) {
            for (String key : slots.keySet()) {
                saved.remove(key);
                saved.remove(key + "#hidden");
            }
        }
        save();
        changed();
    }

    private void save() {
        synchronized (saved) {
            try {
                Files.createDirectories(file.toAbsolutePath().getParent());
                Path temp = file.resolveSibling(file.getFileName() + ".tmp");
                try (Writer out = Files.newBufferedWriter(temp)) {
                    saved.store(out, "Where the widgets are: column,row,width,height (0 = automatic)");
                }
                Files.move(temp, file, StandardCopyOption.REPLACE_EXISTING);
            } catch (IOException e) {
                logger.warn("Could not save {}: {}", file, e.getMessage());
            }
        }
    }
}
