package com.github.ozanaaslan.ts3jbridge.effects;

import java.util.ArrayList;
import java.util.List;

/** The effects somebody added, in their order, and how they are set. Has every {@link Kind} at most once; never changes. */
record Chain(List<Step> steps) {

    record Step(Kind kind, boolean on, List<Integer> values) {

        Step with(boolean on) {
            return new Step(kind, on, values);
        }

        Step with(int index, int value) {
            List<Integer> changed = new ArrayList<>(values);
            changed.set(index, value);
            return new Step(kind, on, List.copyOf(changed));
        }
    }

    static final Chain EMPTY = new Chain(List.of());
    /** At the front of a saved chain. The first version had all of its six effects in every chain, and five bands. */
    private static final String VERSION = "2";

    boolean has(Kind kind) {
        return steps.stream().anyMatch(s -> s.kind == kind);
    }

    /** Only for effects in the chain. */
    Step step(Kind kind) {
        return steps.stream().filter(s -> s.kind == kind).findFirst().orElseThrow();
    }

    /** Changes an effect; nothing happens if it is not in the chain. */
    Chain with(Step step) {
        return new Chain(steps.stream().map(s -> s.kind == step.kind ? step : s).toList());
    }

    /** Adds an effect at its usual place, or changes it. Values that are not given are the usual ones. */
    Chain on(Kind kind, Integer... values) {
        Step step = new Step(kind, true, kind.complete(List.of(values)));
        if (has(kind)) {
            return with(step);
        }
        List<Step> changed = new ArrayList<>(steps);
        int at = 0;
        for (int i = 0; i < changed.size(); i++) {
            if (changed.get(i).kind.compareTo(kind) < 0) {
                at = i + 1;
            }
        }
        changed.add(at, step);
        return new Chain(List.copyOf(changed));
    }

    Chain without(Kind kind) {
        return new Chain(steps.stream().filter(s -> s.kind != kind).toList());
    }

    /** The same, but everything switched off. */
    Chain silent() {
        return new Chain(steps.stream().map(s -> s.with(false)).toList());
    }

    Chain move(Kind kind, int by) {
        List<Step> changed = new ArrayList<>(steps);
        int from = changed.indexOf(step(kind));
        Step moved = changed.remove(from);
        changed.add(Math.max(0, Math.min(changed.size(), from + by)), moved);
        return new Chain(List.copyOf(changed));
    }

    /** For the store and to give to others, e.g. {@code 2;GATE on -48 200 80;LIMITER off -1}. */
    String save() {
        StringBuilder out = new StringBuilder(VERSION);
        for (Step s : steps) {
            out.append(';').append(s.kind).append(s.on ? " on" : " off");
            s.values.forEach(v -> out.append(' ').append(v));
        }
        return out.toString();
    }

    /** Whatever cannot be read (another version, edited by hand) is left out or gets its usual values. */
    static Chain restore(String text) {
        List<Step> steps = new ArrayList<>();
        boolean first = !text.strip().startsWith(VERSION + ";") && !text.strip().equals(VERSION);
        for (String part : text.split(";")) {
            String[] words = part.strip().split("\\s+");
            for (Kind kind : Kind.values()) {
                if (!kind.name().equals(words[0]) || steps.stream().anyMatch(s -> s.kind == kind)) {
                    continue;
                }
                List<Integer> values = new ArrayList<>();
                for (int i = 2; i < words.length; i++) {
                    try {
                        values.add(Integer.valueOf(words[i]));
                    } catch (NumberFormatException unreadable) {
                        values.add(null);
                    }
                }
                boolean on = words.length > 1 && words[1].equals("on");
                if (first && kind == Kind.EQUALIZER && values.size() == 5 && !values.contains(null)) {
                    values = tenBands(values);
                }
                if (on || !first) {
                    steps.add(new Step(kind, on, kind.complete(values)));
                }
            }
        }
        return new Chain(List.copyOf(steps));
    }

    /** From 100, 300, 1000, 3500 and 10000 Hz. */
    private static List<Integer> tenBands(List<Integer> five) {
        int bass = five.get(0);
        int warmth = five.get(1);
        int middle = five.get(2);
        int clarity = five.get(3);
        int air = five.get(4);
        return List.of(bass, bass, warmth, (warmth + middle) / 2, middle, (middle + clarity) / 2, clarity, (clarity + air) / 2, air, air);
    }
}
