package dev.tsjava.api.audio;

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

    /** @param stereo left and right samples interleaved */
    public AudioClip(short[] stereo) {
        this.stereo = stereo.clone();
    }

    /** Reads a WAV, AIFF or AU file of up to 10 minutes. */
    public static AudioClip load(Path file) throws IOException {
        AudioFormat wanted = new AudioFormat(AudioBlock.SAMPLE_RATE, 16, 2, true, false);
        try (AudioInputStream in = AudioSystem.getAudioInputStream(file.toFile());
             AudioInputStream converted = AudioSystem.getAudioInputStream(wanted, in)) {
            int limit = MAX_SECONDS * AudioBlock.SAMPLE_RATE * 4;
            byte[] bytes = converted.readNBytes(limit + 1);
            if (bytes.length > limit) {
                throw new IOException(file.getFileName() + " is longer than " + MAX_SECONDS / 60 + " minutes");
            }
            short[] samples = new short[bytes.length / 4 * 2];
            ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN).asShortBuffer().get(samples);
            return new AudioClip(samples);
        } catch (UnsupportedAudioFileException | IllegalArgumentException e) {
            throw new IOException(file.getFileName() + " cannot be read; use a WAV file", e);
        }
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
        return stereo.length / 2;
    }

    public double seconds() {
        return frames() / (double) AudioBlock.SAMPLE_RATE;
    }

    /** The sample of a frame for one of {@code channels} output channels; mono gets the average of left and right. */
    public int sample(int frame, int channel, int channels) {
        int left = stereo[frame * 2];
        int right = stereo[frame * 2 + 1];
        return channels == 1 ? (left + right) / 2 : channel == 0 ? left : channel == 1 ? right : 0;
    }
}
