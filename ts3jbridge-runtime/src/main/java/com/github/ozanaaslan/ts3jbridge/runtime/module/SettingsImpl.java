package com.github.ozanaaslan.ts3jbridge.runtime.module;

import com.github.ozanaaslan.ts3jbridge.api.log.Logger;
import com.github.ozanaaslan.ts3jbridge.api.settings.Setting;
import com.github.ozanaaslan.ts3jbridge.api.settings.Settings;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Consumer;
import java.util.function.Function;

/** The options of one running module; the module manager shows {@link #items}. */
public final class SettingsImpl implements Settings {

    public enum Kind {
        CHECK,
        TEXT,
        NUMBER,
        CHOICE
    }

    private final JsonStore store;
    private final TimersImpl timers;
    private final List<Item<?>> items = new CopyOnWriteArrayList<>();
    private final AtomicInteger version = new AtomicInteger();

    private final Logger logger;

    SettingsImpl(JsonStore store, TimersImpl timers, Logger logger) {
        this.logger = logger;
        this.store = store;
        this.timers = timers;
    }

    public List<Item<?>> items() {
        return items;
    }

    /** Changes whenever the page must be drawn again: new options, or values set by the module. */
    public int version() {
        return version.get();
    }

    @Override
    public Setting<Boolean> check(String id, String label, boolean fallback) {
        return add(new Item<>(id, label, Kind.CHECK, fallback, 0, 0, List.of(), v -> v instanceof Boolean b ? b : null));
    }

    @Override
    public Setting<String> text(String id, String label, String fallback) {
        return add(new Item<>(id, label, Kind.TEXT, fallback, 0, 0, List.of(), v -> v instanceof String s ? s : null));
    }

    @Override
    public Setting<Integer> number(String id, String label, int fallback, int min, int max) {
        return add(new Item<>(id, label, Kind.NUMBER, fallback, min, max, List.of(),
                v -> v instanceof Number n && n.doubleValue() == n.intValue() && n.intValue() >= min && n.intValue() <= max ? (Integer) n.intValue() : null));
    }

    @Override
    public Setting<String> choice(String id, String label, String fallback, String... options) {
        List<String> all = List.of(options);
        return add(new Item<>(id, label, Kind.CHOICE, fallback, 0, 0, all, v -> v instanceof String s && all.contains(s) ? s : null));
    }

    private synchronized <T> Setting<T> add(Item<T> item) {
        if (!item.id.matches("[\\w.-]+")) {
            throw new IllegalArgumentException("The ID '" + item.id + "' may only contain letters, digits, '_', '-' and '.'");
        }
        if (items.stream().anyMatch(i -> i.id.equals(item.id))) {
            throw new IllegalArgumentException("There already is a setting '" + item.id + "'");
        }
        if (item.check.apply(item.value) == null) {
            throw new IllegalArgumentException("The first value of '" + item.id + "' is not possible: " + item.value);
        }
        T saved = item.check.apply(store.value(item.id));
        if (saved != null) {
            item.value = saved;
        }
        items.add(item);
        version.incrementAndGet();
        return item;
    }

    /** One option with everything needed to draw it. */
    public final class Item<T> implements Setting<T> {

        private final String id;
        private final String label;
        private final Kind kind;
        private final int min;
        private final int max;
        private final List<String> options;
        /** The value if it is allowed, otherwise null. */
        private final Function<Object, T> check;
        private final List<Consumer<? super T>> handlers = new CopyOnWriteArrayList<>();
        private volatile T value;
        private volatile String help = "";

        private Item(String id, String label, Kind kind, T fallback, int min, int max, List<String> options, Function<Object, T> check) {
            this.id = id;
            this.label = label;
            this.kind = kind;
            this.value = fallback;
            this.min = min;
            this.max = max;
            this.options = options;
            this.check = check;
        }

        public String label() {
            return label;
        }

        public Kind kind() {
            return kind;
        }

        public int min() {
            return min;
        }

        public int max() {
            return max;
        }

        public List<String> options() {
            return options;
        }

        public String help() {
            return help;
        }

        @Override
        public T get() {
            return value;
        }

        @Override
        public void set(T newValue) {
            if (change(newValue)) {
                version.incrementAndGet();
            }
        }

        /** From the page itself, which already shows the value. */
        public boolean change(Object newValue) {
            T checked = check.apply(newValue);
            if (checked == null) {
                throw new IllegalArgumentException("Not possible for '" + id + "': " + newValue);
            }
            synchronized (this) {
                if (checked.equals(value)) {
                    return false;
                }
                store.set(id, checked);
                value = checked;
            }
            // Texts may be private. Sliders send many values while they move.
            logger.log(kind == Kind.NUMBER ? Logger.Level.DEBUG : Logger.Level.INFO, "Setting {}: {}", id, kind == Kind.TEXT ? "changed" : checked);
            handlers.forEach(h -> timers.soon(() -> h.accept(checked)));
            return true;
        }

        @Override
        public Setting<T> help(String text) {
            help = text;
            version.incrementAndGet();
            return this;
        }

        @Override
        public Setting<T> onChange(Consumer<? super T> handler) {
            handlers.add(handler);
            return this;
        }
    }
}
