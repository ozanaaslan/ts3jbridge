package com.github.ozanaaslan.ts3jbridge.api.audio;

import java.util.List;

/** Ready-made effects. Every call makes a new one; do not share it between streams. */
public final class Effects {

    private static final List<String> NAMES = List.of("volume", "robot", "echo", "muffled", "telephone", "distortion", "pitch");

    private Effects() {}

    /**
     * An effect by name, for scripts and settings: {@code volume}, {@code robot}, {@code echo},
     * {@code muffled}, {@code telephone}, {@code distortion}, {@code pitch}. {@code amount} is what
     * the effect's method takes first; null uses a typical value.
     */
    public static AudioEffect named(String name, Double amount) {
        return switch (name) {
            case "volume" -> volume(amount == null ? 0.5 : amount);
            case "robot" -> robot(amount == null ? 60 : amount);
            case "echo" -> echo(amount == null ? 0.3 : amount, 0.45);
            case "muffled" -> lowPass(amount == null ? 600 : amount);
            case "telephone" -> telephone();
            case "distortion" -> distortion(amount == null ? 8 : amount);
            case "pitch" -> pitch(amount == null ? 5 : amount);
            default -> throw new IllegalArgumentException("Unknown effect '" + name + "'. Effects: " + String.join(", ", NAMES));
        };
    }

    public static List<String> names() {
        return NAMES;
    }

    /** Louder (above 1) or quieter (below 1); 0 is silence. */
    public static AudioEffect volume(double factor) {
        return b -> {
            short[] s = b.samples();
            for (int i = 0; i < s.length; i++) {
                s[i] = AudioBlock.clip(s[i] * factor);
            }
        };
    }

    /** A metallic voice; {@code hertz} around 30 to 100. */
    public static AudioEffect robot(double hertz) {
        return new AudioEffect() {
            private double phase;

            @Override
            public void process(AudioBlock b) {
                short[] s = b.samples();
                for (int i = 0; i < s.length; i++) {
                    s[i] = AudioBlock.clip(s[i] * Math.sin(phase) * 1.4);
                    if ((i + 1) % b.channels() == 0) {
                        phase = (phase + 2 * Math.PI * hertz / AudioBlock.SAMPLE_RATE) % (2 * Math.PI);
                    }
                }
            }
        };
    }

    /** Repeats after {@code seconds} (at most 2), each time with {@code strength} (0 to 0.9) of the loudness before. */
    public static AudioEffect echo(double seconds, double strength) {
        int frames = (int) (Math.max(0.01, Math.min(2, seconds)) * AudioBlock.SAMPLE_RATE);
        double feedback = Math.max(0, Math.min(0.9, strength));
        return new AudioEffect() {
            private double[] line = new double[0];
            private int at;

            @Override
            public void process(AudioBlock b) {
                if (line.length != frames * b.channels()) {
                    line = new double[frames * b.channels()];
                    at = 0;
                }
                short[] s = b.samples();
                for (int i = 0; i < s.length; i++) {
                    double v = s[i] + line[at] * feedback;
                    line[at] = v;
                    at = (at + 1) % line.length;
                    s[i] = AudioBlock.clip(v);
                }
            }
        };
    }

    /** Lets only low sounds through: like someone talking behind a wall. */
    public static AudioEffect lowPass(double hertz) {
        double a = 1 - Math.exp(-2 * Math.PI * hertz / AudioBlock.SAMPLE_RATE);
        return new AudioEffect() {
            private double[] first = new double[0];
            private double[] second = new double[0];

            @Override
            public void process(AudioBlock b) {
                if (first.length != b.channels()) {
                    first = new double[b.channels()];
                    second = new double[b.channels()];
                }
                short[] s = b.samples();
                for (int i = 0; i < s.length; i++) {
                    int c = i % b.channels();
                    first[c] += a * (s[i] - first[c]);
                    second[c] += a * (first[c] - second[c]);
                    s[i] = AudioBlock.clip(second[c]);
                }
            }
        };
    }

    /** Lets only high sounds through. */
    public static AudioEffect highPass(double hertz) {
        double a = 1 - Math.exp(-2 * Math.PI * hertz / AudioBlock.SAMPLE_RATE);
        return new AudioEffect() {
            private double[] low = new double[0];

            @Override
            public void process(AudioBlock b) {
                if (low.length != b.channels()) {
                    low = new double[b.channels()];
                }
                short[] s = b.samples();
                for (int i = 0; i < s.length; i++) {
                    int c = i % b.channels();
                    low[c] += a * (s[i] - low[c]);
                    s[i] = AudioBlock.clip(s[i] - low[c]);
                }
            }
        };
    }

    /** Thin and narrow like an old phone line. */
    public static AudioEffect telephone() {
        return highPass(500).then(highPass(400)).then(lowPass(3000)).then(volume(2));
    }

    /** Overdriven; {@code strength} from 1 (none) to about 30. */
    public static AudioEffect distortion(double strength) {
        double k = Math.max(1, strength);
        return b -> {
            short[] s = b.samples();
            for (int i = 0; i < s.length; i++) {
                s[i] = AudioBlock.clip(Math.tanh(s[i] / 32768.0 * k) * 32768 * 0.6);
            }
        };
    }

    /** Higher (positive) or lower (negative) voice, in semitones from -12 to 12, at the same speed. */
    public static AudioEffect pitch(double semitones) {
        double ratio = Math.pow(2, Math.max(-12, Math.min(12, semitones)) / 12);
        int window = AudioBlock.SAMPLE_RATE / 25; // 40 ms
        return new AudioEffect() {
            private double[] line = new double[0];
            private int write;
            private double phase;

            // Two read heads run through a short memory at another speed, fading into each other where one jumps back.
            @Override
            public void process(AudioBlock b) {
                int ch = b.channels();
                int size = window * 2;
                if (line.length != size * ch) {
                    line = new double[size * ch];
                    write = 0;
                }
                short[] s = b.samples();
                for (int f = 0; f + 1 <= b.frames(); f++) {
                    double other = (phase + 0.5) % 1;
                    double fade = Math.sin(Math.PI * phase);
                    fade *= fade;
                    for (int c = 0; c < ch; c++) {
                        line[write * ch + c] = s[f * ch + c];
                        double v = read(phase * window, c, ch, size) * fade + read(other * window, c, ch, size) * (1 - fade);
                        s[f * ch + c] = AudioBlock.clip(v);
                    }
                    write = (write + 1) % size;
                    phase = (phase + (1 - ratio) / window + 1) % 1;
                }
            }

            private double read(double delay, int c, int ch, int size) {
                double at = (write - delay + size) % size;
                int i = (int) at;
                double part = at - i;
                // The sample after the newest one is old memory: do not blend into it.
                double next = delay < 1 ? line[i % size * ch + c] : line[(i + 1) % size * ch + c];
                return line[i % size * ch + c] * (1 - part) + next * part;
            }
        };
    }
}
