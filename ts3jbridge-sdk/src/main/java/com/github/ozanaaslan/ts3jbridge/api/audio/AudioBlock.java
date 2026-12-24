package com.github.ozanaaslan.ts3jbridge.api.audio;

/** A few milliseconds of sound, to be changed in place. 16 bit, {@value #SAMPLE_RATE} samples per second. */
public final class AudioBlock {

    public static final int SAMPLE_RATE = 48_000;

    private final short[] samples;
    private final int channels;

    public AudioBlock(short[] samples, int channels) {
        this.samples = samples;
        this.channels = Math.max(1, channels);
    }

    /** The samples, channels interleaved (left, right, left, right...). Write into this array to change the sound. */
    public short[] samples() {
        return samples;
    }

    /** 1 = mono, 2 = stereo, more for surround output. */
    public int channels() {
        return channels;
    }

    /** Samples per channel. */
    public int frames() {
        return samples.length / channels;
    }

    /** Average loudness from 0 (silence) to 1. */
    public double level() {
        double sum = 0;
        for (short s : samples) {
            sum += (double) s * s;
        }
        return samples.length == 0 ? 0 : Math.sqrt(sum / samples.length) / 32768;
    }

    public void silence() {
        java.util.Arrays.fill(samples, (short) 0);
    }

    /** Rounds and limits a value to what a sample can hold. */
    public static short clip(double value) {
        return (short) Math.max(Short.MIN_VALUE, Math.min(Short.MAX_VALUE, Math.round(value)));
    }
}
