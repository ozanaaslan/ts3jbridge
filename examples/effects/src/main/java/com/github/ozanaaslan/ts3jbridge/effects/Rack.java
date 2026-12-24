package com.github.ozanaaslan.ts3jbridge.effects;

import com.github.ozanaaslan.ts3jbridge.api.audio.AudioBlock;
import com.github.ozanaaslan.ts3jbridge.api.audio.AudioEffect;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.function.Supplier;

/** Sends one stream through a {@link Chain}. An effect that is switched on or off, added or removed is faded, so nothing clicks. */
final class Rack implements AudioEffect {

    /** 20 ms. */
    private static final double FADE = 1 / (0.02 * Stage.RATE);

    private static final class Slot {
        private Stage stage;
        private double mix;
        private Chain.Step last;
    }

    private final Supplier<Chain> chain;
    private final Meter meter;
    private final Map<Kind, Slot> slots = new EnumMap<>(Kind.class);

    Rack(Supplier<Chain> chain, Meter meter) {
        this.chain = chain;
        this.meter = meter;
        for (Kind k : Kind.values()) {
            slots.put(k, new Slot());
        }
    }

    @Override
    public void process(AudioBlock block) {
        short[] samples = block.samples();
        int channels = block.channels();
        double[] s = new double[samples.length];
        for (int i = 0; i < s.length; i++) {
            s[i] = samples[i] / 32768.0;
        }
        meter.before.add(s, channels);
        boolean changed = false;
        Chain now = chain.get();
        List<Chain.Step> steps = new ArrayList<>(now.steps());
        slots.forEach((kind, slot) -> {
            if (slot.mix > 0 && !now.has(kind)) {
                steps.add(slot.last.with(false)); // was just removed
            }
        });
        for (Chain.Step step : steps) {
            Slot slot = slots.get(step.kind());
            if (!step.on() && slot.mix == 0) {
                slot.stage = null; // next time it starts afresh
                continue;
            }
            if (slot.stage == null) {
                slot.stage = Stage.of(step.kind());
            }
            slot.last = step;
            changed = true;
            double before = Meter.power(s);
            double[] original = slot.mix < 1 || !step.on() ? s.clone() : null;
            slot.stage.process(s, channels, step.values());
            if (original != null) {
                for (int i = 0; i < s.length; i++) {
                    if (i % channels == 0) {
                        slot.mix = Math.max(0, Math.min(1, slot.mix + (step.on() ? FADE : -FADE)));
                    }
                    s[i] = original[i] + (s[i] - original[i]) * slot.mix;
                }
            }
            meter.changed(step.kind(), before, Meter.power(s));
        }
        if (changed) { // otherwise leave every bit as it is
            for (int i = 0; i < s.length; i++) {
                samples[i] = AudioBlock.clip(s[i] * 32768);
            }
        }
        meter.after.add(s, channels);
    }
}
