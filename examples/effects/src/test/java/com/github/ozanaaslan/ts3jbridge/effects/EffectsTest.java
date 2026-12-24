package com.github.ozanaaslan.ts3jbridge.effects;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.github.ozanaaslan.ts3jbridge.api.audio.AudioBlock;
import org.junit.jupiter.api.Test;

class EffectsTest {

    private Chain chain = Chain.EMPTY;
    private final Meter meter = new Meter();
    private final Rack rack = new Rack(() -> chain, meter);

    private static short[] tone(double hertz, double db, double seconds) {
        short[] s = new short[(int) (seconds * 48_000)];
        for (int i = 0; i < s.length; i++) {
            s[i] = AudioBlock.clip(Math.sin(2 * Math.PI * hertz * i / 48_000) * 32767 * Stage.gain(db));
        }
        return s;
    }

    /** Sends the sound through in TeamSpeak's blocks and gives the peak of the last fifth in dB. */
    private double after(short[] sound) {
        for (int i = 0; i + 960 <= sound.length; i += 960) {
            short[] block = java.util.Arrays.copyOfRange(sound, i, i + 960);
            rack.process(new AudioBlock(block, 1));
            System.arraycopy(block, 0, sound, i, 960);
        }
        int peak = 0;
        for (int i = sound.length * 4 / 5; i < sound.length; i++) {
            peak = Math.max(peak, Math.abs(sound[i]));
        }
        return Stage.db(peak / 32768.0);
    }

    @Test
    void offChangesNothing() {
        short[] sound = tone(440, -10, 0.1);
        short[] same = sound.clone();
        after(sound);
        assertArrayEquals(same, sound);
        assertEquals(-10, meter.before.take(), 0.1);
        assertEquals(-10, meter.after.take(), 0.1);
    }

    @Test
    void gateClosesBelowItsLevel() {
        chain = Chain.EMPTY.on(Kind.GATE, -40);
        assertTrue(after(tone(200, -50, 1)) < -80);
        assertEquals(-20, after(tone(200, -20, 1)), 0.5);
        assertTrue(after(tone(200, -50, 1.5)) < -80);
    }

    @Test
    void equalizerReachesItsBandAndLeavesTheOthers() {
        double[] hertz = Tone.Equalizer.HERTZ.clone();
        hertz[0] = 25; // the ends reach further
        hertz[9] = 20_000;
        for (int band = 0; band < 10; band++) {
            for (int db : new int[] {-9, 9}) {
                Integer[] values = {0, 0, 0, 0, 0, 0, 0, 0, 0, 0};
                values[band] = db;
                chain = Chain.EMPTY.on(Kind.EQUALIZER, values);
                assertEquals(-20 + db, after(tone(hertz[band], -20, 0.5)), 1, "band " + band);
                assertEquals(-20, after(tone(band < 5 ? 10_000 : 60, -20, 0.5)), 1, "far from band " + band);
            }
        }
    }

    @Test
    void deEsserSoftensHighSoundsOnly() {
        chain = Chain.EMPTY.on(Kind.DE_ESSER, 100);
        assertTrue(after(tone(9100, -20, 0.5)) < -24);
        assertEquals(-20, after(tone(300, -20, 0.5)), 0.5);
    }

    @Test
    void compressorBringsLoudAndQuietTogether() {
        chain = Chain.EMPTY.on(Kind.COMPRESSOR, -30, 4, 6);
        double loud = after(tone(500, -6, 1));
        double quiet = after(tone(500, -36, 1));
        assertEquals(-30, quiet, 0.5); // only the boost
        assertTrue(loud > -20 && loud < -14, "loud " + loud); // 24 dB above becomes about 6, plus the boost
    }

    @Test
    void evenVolumeMakesPeopleEquallyLoud() {
        chain = Chain.EMPTY.on(Kind.EVEN_VOLUME, -20);
        double loud = after(tone(500, -8, 6));
        Rack other = new Rack(() -> chain, new Meter());
        short[] quiet = tone(500, -32, 6);
        for (int i = 0; i + 960 <= quiet.length; i += 960) {
            short[] block = java.util.Arrays.copyOfRange(quiet, i, i + 960);
            other.process(new AudioBlock(block, 1));
            System.arraycopy(block, 0, quiet, i, 960);
        }
        assertEquals(-17, loud, 1); // the peak of a tone is 3 dB above its loudness
        assertEquals(-17, Stage.db(new AudioBlock(java.util.Arrays.copyOfRange(quiet, 240_000, 288_000), 1).level()) + 3, 1);
        assertTrue(after(tone(500, -60, 3)) < -45, "noise in pauses is not turned up without end");
    }

    @Test
    void limiterIsNeverExceededAndSwitchingDoesNotClick() {
        chain = Chain.EMPTY.on(Kind.LIMITER, -12);
        after(tone(100, -60, 0.1));
        short[] loud = tone(100, 0, 0.5);
        after(loud);
        for (short s : loud) {
            assertTrue(Stage.db(Math.abs(s) / 32768.0) < -11.9);
        }
        chain = Chain.EMPTY;
        short[] next = tone(100, 0, 0.5);
        after(next);
        for (int i = 1; i < next.length; i++) {
            assertTrue(Math.abs(next[i] - next[i - 1]) < 700, "jump at " + i);
        }
    }

    @Test
    void stereoKeepsItsSides() {
        chain = Presets.READY.get("Radio");
        short[] stereo = new short[1920];
        for (int n = 0; n < 40; n++) {
            for (int i = 0; i < 960; i++) {
                stereo[2 * i] = AudioBlock.clip(Math.sin(i * 0.1) * 8000);
                stereo[2 * i + 1] = 0;
            }
            rack.process(new AudioBlock(stereo, 2));
        }
        for (int i = 0; i < 960; i++) {
            assertEquals(0, stereo[2 * i + 1]);
        }
    }

    @Test
    void chainSurvivesSavingAndNonsense() {
        Chain c = Presets.READY.get("Clear voice").move(Kind.LIMITER, -3).move(Kind.GATE, -5);
        c = c.with(c.step(Kind.EQUALIZER).with(false));
        assertEquals(c, Chain.restore(c.save()));
        assertEquals(Kind.GATE, c.steps().get(0).kind());
        assertEquals(Kind.LIMITER, c.steps().get(2).kind());
        assertEquals(Chain.EMPTY, Chain.restore(""));
        assertEquals(Chain.EMPTY, Chain.restore(Chain.EMPTY.save()));
        assertEquals(Chain.EMPTY, Chain.restore("some words; from the clipboard"));
        Chain odd = Chain.restore("2;LIMITER on 999;NEW on 1;COMPRESSOR on x;LIMITER off 1");
        assertEquals(2, odd.steps().size());
        assertEquals(0, odd.step(Kind.LIMITER).values().get(0));
        assertEquals(3, odd.step(Kind.COMPRESSOR).values().get(1));
    }

    @Test
    void chainsOfTheFirstVersionStillWork() {
        Chain c = Chain.restore("GATE off -48;EQUALIZER on 4 1 -2 4 2;DE_ESSER off 50;COMPRESSOR on -30 4 6;EVEN_VOLUME off -20;LIMITER on -1");
        assertEquals(java.util.List.of(Kind.EQUALIZER, Kind.COMPRESSOR, Kind.LIMITER), c.steps().stream().map(Chain.Step::kind).toList());
        assertEquals(java.util.List.of(4, 4, 1, 0, -2, 1, 4, 3, 2, 2), c.step(Kind.EQUALIZER).values());
        assertEquals(java.util.List.of(-30, 4, 6, 5, 120), c.step(Kind.COMPRESSOR).values());
    }

    @Test
    void filterCutsBothEnds() {
        chain = Chain.EMPTY.on(Kind.FILTER, 200, 5);
        assertTrue(after(tone(80, -10, 0.5)) < -38);
        assertTrue(after(tone(12_000, -10, 0.5)) < -38);
        assertEquals(-10, after(tone(1000, -10, 0.5)), 0.3);
    }

    @Test
    void expanderMakesQuietQuieter() {
        chain = Chain.EMPTY.on(Kind.EXPANDER, -40, 3);
        assertEquals(-20, after(tone(500, -20, 1)), 0.3);
        assertEquals(-70, after(tone(500, -50, 1)), 2);
    }

    @Test
    void multibandLeavesQuietSoundsAsTheyAreAndTurnsOnlyLoudBandsDown() {
        chain = Chain.EMPTY.on(Kind.MULTIBAND, -20, -20, -20, 4, 0);
        for (double hertz : new double[] {60, 250, 800, 3000, 9000}) {
            assertEquals(-32, after(tone(hertz, -32, 0.6)), 0.5, "at " + hertz);
        }
        assertTrue(after(tone(800, -4, 0.6)) < -10);
    }

    /** How strong one frequency is in the last half, in dB. */
    private static double strength(short[] sound, double hertz) {
        double re = 0;
        double im = 0;
        int from = sound.length / 2;
        for (int i = from; i < sound.length; i++) {
            double window = 1 - Math.cos(2 * Math.PI * (i - from) / (sound.length - from));
            re += window * sound[i] * Math.cos(2 * Math.PI * hertz * i / 48_000);
            im += window * sound[i] * Math.sin(2 * Math.PI * hertz * i / 48_000);
        }
        return Stage.db(2 * Math.hypot(re, im) / (sound.length - from) / 32768);
    }

    @Test
    void bassAndExciterAddOvertones() {
        chain = Chain.EMPTY.on(Kind.BASS, 100, 150);
        short[] low = tone(100, -20, 1);
        after(low);
        assertTrue(strength(low, 200) > -50, "octave " + strength(low, 200));
        chain = Chain.EMPTY.on(Kind.EXCITER, 100, 4);
        short[] high = tone(5000, -30, 1);
        after(high);
        assertTrue(strength(high, 15_000) > -60, "overtone " + strength(high, 15_000));
        assertEquals(-20, after(tone(200, -20, 1)), 0.5);
    }

    @Test
    void pitchMovesTheToneWithoutHoles() {
        for (int semitones : new int[] {-12, -5, 4, 12}) {
            chain = Chain.EMPTY;
            after(new short[4800]);
            chain = Chain.EMPTY.on(Kind.PITCH, semitones);
            short[] sound = tone(220, -12, 1.5);
            after(sound);
            double wanted = 220 * Math.pow(2, semitones / 12.0);
            assertEquals(-12, strength(sound, wanted), 1.5, semitones + " semitones");
            assertTrue(strength(sound, 220) < -30, "the old tone is gone at " + semitones);
            for (int i = 24_000; i + 480 < sound.length; i += 480) {
                int peak = 0;
                for (int k = 0; k < 480; k++) {
                    peak = Math.max(peak, Math.abs(sound[i + k]));
                }
                assertTrue(peak > 3000 || wanted < 150, "hole at " + i + " with " + semitones);
            }
        }
    }

    @Test
    void echoAndReverbGoOnAfterwardsAndEnd() {
        for (Chain c : new Chain[] {Chain.EMPTY.on(Kind.ECHO, 300, 80, 100), Chain.EMPTY.on(Kind.REVERB, 100, 100)}) {
            chain = c;
            assertTrue(after(tone(400, -12, 2)) < 0.1, "does not build up");
            short[] silence = new short[48_000];
            after(silence);
            int peak = 0;
            for (short s : silence) {
                peak = Math.max(peak, Math.abs(s));
            }
            assertTrue(peak > 500, "goes on");
            assertTrue(after(new short[48_000 * 12]) < -50, "ends");
        }
    }

    @Test
    void maximizerIsLouderButNotTooLoud() {
        chain = Chain.EMPTY.on(Kind.MAXIMIZER, 12, -3);
        assertEquals(-18, after(tone(500, -30, 0.5)), 0.3);
        assertEquals(-3, after(tone(500, -4, 0.5)), 0.3);
    }

    @Test
    void everythingAtOnceStaysFiniteFastAndCanBeRemoved() {
        for (Kind kind : Kind.values()) {
            for (boolean most : new boolean[] {false, true}) { // both ends of all sliders
                chain = Chain.EMPTY.on(kind, kind.values.stream().map(v -> most ? v.max() : v.min()).toArray(Integer[]::new));
                assertTrue(after(tone(300, -6, 0.2)) <= 0, kind.name());
            }
        }
        chain = Chain.EMPTY;
        for (Kind kind : Kind.values()) {
            chain = chain.on(kind);
        }
        assertEquals(Kind.values().length, chain.steps().size());
        after(tone(300, -20, 5));
        long start = System.nanoTime();
        after(tone(300, -20, 10));
        double share = (System.nanoTime() - start) / 10e9;
        assertTrue(share < 0.2, "takes " + share + " of the time");
        chain = Chain.EMPTY; // fades out, then every bit is as it was
        after(new short[4800]);
        short[] sound = tone(440, -10, 0.1);
        short[] same = sound.clone();
        after(sound);
        assertArrayEquals(same, sound);
    }

    @Test
    void spectrumShowsTheTone() {
        meter.after.takeRecent();
        after(tone(1000, -20, 0.2));
        double[] bands = Spectrum.bands(meter.after.takeRecent());
        int most = 0;
        for (int i = 0; i < bands.length; i++) {
            most = bands[i] > bands[most] ? i : most;
        }
        assertEquals(-20, bands[most], 2);
        assertEquals(1000, 50 * Math.pow(320, most / (bands.length - 1.0)), 90);
    }

    @Test
    void trialTakesFiveSecondsAndPlaysThemThroughAnyChain() {
        EffectsModule.Trial trial = new EffectsModule.Trial();
        short[] block = tone(300, -20, 0.02);
        assertEquals(false, trial.take(new AudioBlock(block, 1)));
        trial.record();
        for (int i = 0; i < 250; i++) {
            assertTrue(trial.isRecording());
            assertTrue(trial.take(new AudioBlock(block.clone(), 1)));
        }
        assertTrue(trial.isReady());
        assertEquals(48_000 * 5, trial.through(Chain.EMPTY).frames());
        assertEquals(block[100], trial.through(Chain.EMPTY).sample(100, 0, 1), 1);
    }
}
