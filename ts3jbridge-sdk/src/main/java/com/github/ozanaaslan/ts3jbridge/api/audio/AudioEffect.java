package com.github.ozanaaslan.ts3jbridge.api.audio;

/**
 * Changes sound as it passes through. Runs on TeamSpeak's audio threads about 50 to 100 times per
 * second, so it must be fast: no files, network or waiting. An effect with memory (echo, filters)
 * belongs to one stream only. See {@link Effects} for ready-made ones.
 */
@FunctionalInterface
public interface AudioEffect {

    void process(AudioBlock block);

    /** This effect, then {@code next}. */
    default AudioEffect then(AudioEffect next) {
        return block -> {
            process(block);
            next.process(block);
        };
    }
}
