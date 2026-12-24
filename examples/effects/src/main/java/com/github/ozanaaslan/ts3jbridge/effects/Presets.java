package com.github.ozanaaslan.ts3jbridge.effects;

import com.github.ozanaaslan.ts3jbridge.api.store.Store;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Ready-made chains, and those the user saved. */
final class Presets {

    static final Map<String, Chain> READY = new LinkedHashMap<>();

    static {
        READY.put("Nothing", Chain.EMPTY);
        READY.put("Clear voice", Chain.EMPTY.on(Kind.FILTER, 80).on(Kind.GATE, -50).on(Kind.EQUALIZER, -4, -3, -2, -1, 0, 1, 3, 2, 2, 2)
                .on(Kind.DE_ESSER, 40).on(Kind.COMPRESSOR, -24, 3, 5).on(Kind.LIMITER, -1));
        READY.put("Studio", Chain.EMPTY.on(Kind.FILTER, 70).on(Kind.EXPANDER, -48, 2).on(Kind.EQUALIZER, 1, 2, -2, -2, 0, 1, 2, 1, 2, 3)
                .on(Kind.DE_ESSER, 50).on(Kind.MULTIBAND, -28, -26, -36, 3, 5).on(Kind.EXCITER, 20).on(Kind.LIMITER, -1));
        READY.put("Radio", Chain.EMPTY.on(Kind.GATE, -46).on(Kind.EQUALIZER, 3, 4, 1, -1, -2, 1, 4, 3, 2, 2).on(Kind.DE_ESSER, 60)
                .on(Kind.COMPRESSOR, -32, 6, 8).on(Kind.BASS, 30, 150).on(Kind.MAXIMIZER, 4, -2));
        READY.put("Warm", Chain.EMPTY.on(Kind.EQUALIZER, 2, 3, 3, 1, 0, 0, -1, -2, -3, -3).on(Kind.COMPRESSOR, -22, 2, 3).on(Kind.LIMITER, -1));
        READY.put("Same volume", Chain.EMPTY.on(Kind.EVEN_VOLUME, -20).on(Kind.LIMITER, -3));
        READY.put("Phone", Chain.EMPTY.on(Kind.FILTER, 450, 3).on(Kind.COMPRESSOR, -30, 6, 10).on(Kind.LIMITER, -2));
        READY.put("Concert hall", Chain.EMPTY.on(Kind.REVERB, 85, 35).on(Kind.LIMITER, -1));
    }

    private static final String KEY = "preset:";
    private final Store store;

    Presets(Store store) {
        this.store = store;
    }

    /** The names of the user's own. */
    List<String> own() {
        List<String> names = new ArrayList<>();
        store.keys().stream().filter(k -> k.startsWith(KEY)).map(k -> k.substring(KEY.length())).sorted(String.CASE_INSENSITIVE_ORDER).forEach(names::add);
        return names;
    }

    Chain get(String name) {
        return READY.containsKey(name) ? READY.get(name) : Chain.restore(store.get(KEY + name, ""));
    }

    /** False if this is the name of a ready-made one, or none. */
    boolean save(String name, Chain chain) {
        if (name.isBlank() || READY.containsKey(name.strip())) {
            return false;
        }
        store.set(KEY + name.strip(), chain.save());
        return true;
    }

    void remove(String name) {
        store.remove(KEY + name);
    }
}
