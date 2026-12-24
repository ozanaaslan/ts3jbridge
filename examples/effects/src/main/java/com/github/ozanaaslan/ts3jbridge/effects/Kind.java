package com.github.ozanaaslan.ts3jbridge.effects;

import java.util.ArrayList;
import java.util.List;

/** The effects a chain can have, in their usual order. */
enum Kind {
    FILTER("Filter", Group.TONE, "Removes rumble below and hiss above", new Value("Nothing below", "Hz", 20, 500, 80),
            new Value("Nothing above", "kHz", 3, 20, 20)),
    GATE("Noise gate", Group.VOLUME, "Silence while nobody talks", new Value("Opens at", "dB", -70, -20, -48), new Value("Stays open", "ms", 50, 1000, 200),
            new Value("Quieter by", "dB", 6, 80, 80)),
    EXPANDER("Expander", Group.VOLUME, "Quiet sounds get quieter, softer than a gate", new Value("Below", "dB", -70, -20, -45), new Value("Ratio", ": 1", 1, 6, 2)),
    EQUALIZER("Equalizer", Group.TONE, "Ten bands from low to high", new Value("60", "dB", -12, 12, 0), new Value("120", "dB", -12, 12, 0),
            new Value("250", "dB", -12, 12, 0), new Value("500", "dB", -12, 12, 0), new Value("1k", "dB", -12, 12, 0), new Value("2k", "dB", -12, 12, 0),
            new Value("4k", "dB", -12, 12, 0), new Value("6k", "dB", -12, 12, 0), new Value("10k", "dB", -12, 12, 0), new Value("15k", "dB", -12, 12, 0)),
    DE_ESSER("De-esser", Group.TONE, "Softer s and sh sounds", new Value("Strength", "%", 0, 100, 50)),
    COMPRESSOR("Compressor", Group.VOLUME, "Loud and quiet words closer together", new Value("Starts at", "dB", -50, 0, -24), new Value("Ratio", ": 1", 1, 20, 3),
            new Value("Boost", "dB", 0, 18, 6), new Value("Attack", "ms", 1, 100, 5), new Value("Release", "ms", 20, 1000, 120)),
    MULTIBAND("Multiband compressor", Group.VOLUME, "Lows, middle and highs on their own", new Value("Lows start at", "dB", -50, 0, -28),
            new Value("Middle starts at", "dB", -50, 0, -26), new Value("Highs start at", "dB", -60, 0, -36), new Value("Ratio", ": 1", 1, 20, 3),
            new Value("Boost", "dB", 0, 18, 4)),
    BASS("Bass enhancer", Group.TONE, "Deeper, also on small speakers", new Value("Amount", "%", 0, 100, 40), new Value("Up to", "Hz", 60, 300, 150)),
    EXCITER("Exciter", Group.TONE, "Adds fresh highs to a dull sound", new Value("Amount", "%", 0, 100, 30), new Value("From", "kHz", 2, 10, 4)),
    CRYSTALIZER("Crystalizer", Group.TONE, "Crisper beginnings of words", new Value("Amount", "%", 0, 100, 40)),
    PITCH("Pitch", Group.SPACE, "A higher or lower voice, about 20 ms later", new Value("Semitones", "", -12, 12, -3)),
    ECHO("Echo", Group.SPACE, "Repeats what was said", new Value("After", "ms", 50, 1000, 300), new Value("Repeats", "%", 0, 80, 35), new Value("Amount", "%", 0, 100, 40)),
    REVERB("Reverb", Group.SPACE, "Sounds like a room or a hall", new Value("Room size", "%", 0, 100, 50), new Value("Amount", "%", 0, 100, 25)),
    EVEN_VOLUME("Even volume", Group.VOLUME, "Slowly brings every voice to the same loudness", new Value("Loudness", "dB", -36, -10, -20)),
    LEVEL("Volume", Group.VOLUME, "Louder or quieter as a whole", new Value("Volume", "dB", -30, 30, 0)),
    MAXIMIZER("Maximizer", Group.VOLUME, "As loud as possible without crackling", new Value("Boost", "dB", 0, 24, 6), new Value("At most", "dB", -18, 0, -1)),
    LIMITER("Limiter", Group.VOLUME, "Never louder than this", new Value("At most", "dB", -18, 0, -1));

    enum Group {
        VOLUME("Volume"), TONE("Tone"), SPACE("Voice and room");

        final String label;

        Group(String label) {
            this.label = label;
        }
    }

    /** One slider. */
    record Value(String label, String unit, int min, int max, int usual) {}

    final String label;
    final Group group;
    final String help;
    final List<Value> values;

    Kind(String label, Group group, String help, Value... values) {
        this.label = label;
        this.group = group;
        this.help = help;
        this.values = List.of(values);
    }

    /** These values within their limits, and the usual ones where there are too few. */
    List<Integer> complete(List<Integer> some) {
        List<Integer> all = new ArrayList<>();
        for (int i = 0; i < values.size(); i++) {
            Value v = values.get(i);
            all.add(i < some.size() && some.get(i) != null ? Math.max(v.min(), Math.min(v.max(), some.get(i))) : v.usual());
        }
        return List.copyOf(all);
    }
}
