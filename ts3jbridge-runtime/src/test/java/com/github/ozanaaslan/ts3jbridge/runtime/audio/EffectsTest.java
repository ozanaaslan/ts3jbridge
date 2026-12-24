package com.github.ozanaaslan.ts3jbridge.runtime.audio;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.github.ozanaaslan.ts3jbridge.api.audio.AudioBlock;
import com.github.ozanaaslan.ts3jbridge.api.audio.AudioClip;
import com.github.ozanaaslan.ts3jbridge.api.audio.AudioEffect;
import com.github.ozanaaslan.ts3jbridge.api.audio.Effects;
import java.io.ByteArrayInputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import javax.sound.sampled.AudioFileFormat;
import javax.sound.sampled.AudioFormat;
import javax.sound.sampled.AudioInputStream;
import javax.sound.sampled.AudioSystem;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class EffectsTest {

    /** Sends one second of a tone through the effect in 10 ms blocks. */
    private static short[] run(AudioEffect effect, double hertz, int channels) {
        short[] all = new short[AudioBlock.SAMPLE_RATE * channels];
        for (int i = 0; i < all.length; i++) {
            all[i] = AudioBlock.clip(8000 * Math.sin(2 * Math.PI * hertz * (i / channels) / AudioBlock.SAMPLE_RATE));
        }
        int size = 480 * channels;
        for (int at = 0; at < all.length; at += size) {
            short[] block = java.util.Arrays.copyOfRange(all, at, at + size);
            effect.process(new AudioBlock(block, channels));
            System.arraycopy(block, 0, all, at, size);
        }
        return all;
    }

    private static double level(short[] s) {
        return new AudioBlock(s, 1).level();
    }

    /** Strength of one frequency (Goertzel), skipping the first tenth of a second. */
    private static double strength(short[] s, double hertz) {
        double re = 0;
        double im = 0;
        for (int i = 4800; i < s.length; i++) {
            double w = 2 * Math.PI * hertz * i / AudioBlock.SAMPLE_RATE;
            re += s[i] * Math.cos(w);
            im += s[i] * Math.sin(w);
        }
        return Math.hypot(re, im) / (s.length - 4800);
    }

    @Test
    void filtersKeepTheRightSounds() {
        assertTrue(level(run(Effects.lowPass(600), 100, 1)) > 5 * level(run(Effects.lowPass(600), 4000, 1)));
        assertTrue(level(run(Effects.highPass(600), 4000, 1)) > 5 * level(run(Effects.highPass(600), 60, 1)));
    }

    @Test
    void pitchMovesTheTone() {
        short[] up = run(Effects.pitch(12), 400, 1);
        assertTrue(strength(up, 800) > 3 * strength(up, 400), strength(up, 800) + " / " + strength(up, 400));
        short[] down = run(Effects.pitch(-12), 400, 1);
        assertTrue(strength(down, 200) > 3 * strength(down, 400), strength(down, 200) + " / " + strength(down, 400));
    }

    @Test
    void everyNamedEffectWorksInMonoAndStereoAndIsFastEnough() {
        for (String name : Effects.names()) {
            for (int channels = 1; channels <= 2; channels++) {
                AudioEffect effect = Effects.named(name, null);
                run(effect, 300, channels); // warm up
                long t0 = System.nanoTime();
                short[] out = run(effect, 300, channels);
                long ms = (System.nanoTime() - t0) / 1_000_000;
                assertTrue(level(out) > 0.005 && level(out) < 0.9, name + " level " + level(out));
                assertTrue(ms < 200, name + " took " + ms + " ms for one second of sound");
            }
        }
        assertThrows(IllegalArgumentException.class, () -> Effects.named("nope", null));
    }

    @Test
    void wavFilesAreConverted(@TempDir Path dir) throws Exception {
        AudioFormat format = new AudioFormat(22_050, 16, 1, true, false);
        byte[] half = new byte[22_050]; // half a second
        Path wav = dir.resolve("a.wav");
        AudioSystem.write(new AudioInputStream(new ByteArrayInputStream(half), format, half.length / 2), AudioFileFormat.Type.WAVE, wav.toFile());
        assertEquals(0.5, AudioClip.load(wav).seconds(), 0.01);
        Path text = Files.writeString(dir.resolve("b.wav"), "not sound");
        assertThrows(java.io.IOException.class, () -> AudioClip.load(text));
        assertEquals(0.25, AudioClip.tone(440, 0.25).seconds(), 0.001);
    }
}
