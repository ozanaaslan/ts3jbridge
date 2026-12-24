package com.github.ozanaaslan.ts3jbridge.api.audio;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.file.Path;
import javax.sound.sampled.AudioFormat;
import javax.sound.sampled.AudioInputStream;
import javax.sound.sampled.AudioSystem;
import javax.sound.sampled.UnsupportedAudioFileException;

/** A sound in memory, stereo with {@link AudioBlock#SAMPLE_RATE} samples per second. */
public final class AudioClip {

    private static final int MAX_SECONDS = 600;

    private final short[] stereo;
    private final int first;
    private final int frames;
    private final double volume;

    /** @param stereo left and right samples interleaved */
    public AudioClip(short[] stereo) {
        this(stereo.clone(), 0, stereo.length / 2, 1);
    }

    private AudioClip(short[] stereo, int first, int frames, double volume) {
        this.stereo = stereo;
        this.first = first;
        this.frames = frames;
        this.volume = volume;
    }

    /** Reads a WAV, AIFF or AU file of up to 10 minutes. */
    public static AudioClip load(Path file) throws IOException {
        try (AudioInputStream in = AudioSystem.getAudioInputStream(file.toFile())) {
            return read(in);
        } catch (UnsupportedAudioFileException e) {
            throw new IOException(file.getFileName() + " cannot be read; use a WAV file", e);
        }
    }

    /** Reads up to 10 minutes of uncompressed sound and converts it, for sounds that do not come from a WAV file. */
    public static AudioClip read(AudioInputStream in) throws IOException {
        AudioFormat wanted = new AudioFormat(AudioBlock.SAMPLE_RATE, 16, 2, true, false);
        try (AudioInputStream converted = AudioSystem.getAudioInputStream(wanted, in)) {
            int limit = MAX_SECONDS * AudioBlock.SAMPLE_RATE * 4;
            byte[] bytes = converted.readNBytes(limit + 1);
            if (bytes.length > limit) {
                throw new IOException("The sound is longer than " + MAX_SECONDS / 60 + " minutes");
            }
            short[] samples = new short[bytes.length / 4 * 2];
            ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN).asShortBuffer().get(samples);
            return new AudioClip(samples, 0, samples.length / 2, 1);
        } catch (IllegalArgumentException e) {
            throw new IOException("This kind of sound cannot be converted: " + in.getFormat(), e);
        }
    }

    /** The same sound louder (above 1) or quieter (below 1). */
    public AudioClip volume(double factor) {
        return new AudioClip(stereo, first, frames, volume * Math.max(0, factor));
    }

    /** A part of this sound, in seconds from its start. Times outside of it are moved to its edges. */
    public AudioClip cut(double from, double to) {
        int start = frame(from);
        return new AudioClip(stereo, first + start, Math.max(0, frame(to) - start), volume);
    }

    private int frame(double seconds) {
        return (int) Math.max(0, Math.min(frames, Math.round(seconds * AudioBlock.SAMPLE_RATE)));
    }

    /** A plain tone, handy for signals and tests. */
    public static AudioClip tone(double hertz, double seconds) {
        int frames = (int) (Math.max(0, Math.min(MAX_SECONDS, seconds)) * AudioBlock.SAMPLE_RATE);
        int fade = AudioBlock.SAMPLE_RATE / 100;
        short[] s = new short[frames * 2];
        for (int f = 0; f < frames; f++) {
            double edge = Math.min(1, Math.min(f, frames - f) / (double) fade);
            s[f * 2] = s[f * 2 + 1] = AudioBlock.clip(Math.sin(2 * Math.PI * hertz * f / AudioBlock.SAMPLE_RATE) * 8000 * edge);
        }
        return new AudioClip(s);
    }

    public int frames() {
        return frames;
    }

    public double seconds() {
        return frames() / (double) AudioBlock.SAMPLE_RATE;
    }

    /** The sample of a frame for one of {@code channels} output channels; mono gets the average of left and right. */
    public int sample(int frame, int channel, int channels) {
        int left = stereo[(first + frame) * 2];
        int right = stereo[(first + frame) * 2 + 1];
        int sample = channels == 1 ? (left + right) / 2 : channel == 0 ? left : channel == 1 ? right : 0;
        return volume == 1 ? sample : (int) Math.round(sample * volume);
    }
}
