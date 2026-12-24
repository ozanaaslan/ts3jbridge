package com.github.ozanaaslan.ts3jbridge.effects;

import com.github.ozanaaslan.ts3jbridge.api.audio.AudioBlock;
import com.github.ozanaaslan.ts3jbridge.api.audio.AudioClip;
import com.github.ozanaaslan.ts3jbridge.api.audio.Sound;
import com.github.ozanaaslan.ts3jbridge.api.client.Server;
import com.github.ozanaaslan.ts3jbridge.api.event.EventPriority;
import com.github.ozanaaslan.ts3jbridge.api.event.sdk.EditCapturedVoiceDataEvent;
import com.github.ozanaaslan.ts3jbridge.api.event.sdk.EditPlaybackVoiceDataEvent;
import com.github.ozanaaslan.ts3jbridge.api.log.Logger;
import com.github.ozanaaslan.ts3jbridge.api.module.Module;
import com.github.ozanaaslan.ts3jbridge.api.store.Store;
import com.github.ozanaaslan.ts3jbridge.api.ui.Panel;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/** Effect chains for your microphone and for the voices of others, in the manner of Easy Effects on Linux. */
public final class EffectsModule extends Module {

    /** One of the two chains. */
    static final class Target {
        final String label;
        final String key;
        final Meter meter = new Meter();
        private final Store store;
        private volatile Chain chain;
        private volatile boolean off;
        private final Logger logger;

        Target(String label, String key, Store store, Logger logger) {
            this.logger = logger;
            this.label = label;
            this.key = key;
            this.store = store;
            this.chain = Chain.restore(store.get(key, ""));
            this.off = store.get(key + ".off", "").equals("yes");
            logger.info("{}: chain {}{}", label, chain.save(), off ? ", off" : "");
        }

        Chain chain() {
            return chain;
        }

        /** What the sound goes through at the moment. */
        Chain heard() {
            Chain now = chain;
            return off ? now.silent() : now;
        }

        /** @param save false while a slider is still moving */
        void set(Chain changed, boolean save) {
            chain = changed;
            if (save) {
                store.set(key, changed.save());
                logger.debug("{}: chain {}", label, changed.save());
            }
        }

        boolean isOff() {
            return off;
        }

        /** Switches the whole chain, for comparing; the effects keep their own switches. */
        void setOff(boolean value) {
            off = value;
            store.set(key + ".off", value ? "yes" : "no");
            logger.info("{}: effects {}", label, value ? "off" : "on");
        }
    }

    /** Records a few words, which can then be heard with every setting. Nobody else hears them. */
    static class Trial {
        static final int SECONDS = 5;
        private final short[] words = new short[SECONDS * AudioBlock.SAMPLE_RATE];
        private volatile int length;
        private volatile boolean recording;
        private volatile String problem = "";

        void record() {
            problem = "";
            length = 0;
            recording = true;
        }

        void cancel() {
            recording = false;
            length = 0;
        }

        boolean isRecording() {
            return recording;
        }

        boolean isReady() {
            return !recording && length == words.length;
        }

        double progress() {
            return length / (double) words.length;
        }

        /** Empty if there is none. */
        String problem() {
            return problem;
        }

        void problem(String text) {
            problem = text;
        }

        /** @return whether the block was taken */
        synchronized boolean take(AudioBlock block) {
            if (!recording) {
                return false;
            }
            int n = length;
            for (int i = 0; i < block.frames() && n < words.length; i++) {
                words[n++] = block.samples()[i * block.channels()];
            }
            length = n;
            recording = n < words.length;
            return true;
        }

        /** The words in stereo, sent through this chain. */
        AudioClip through(Chain chain) {
            short[] mono = words.clone();
            Rack rack = new Rack(() -> chain, new Meter());
            short[] stereo = new short[2 * mono.length];
            for (int i = 0; i + 960 <= mono.length; i += 960) {
                short[] block = java.util.Arrays.copyOfRange(mono, i, i + 960);
                rack.process(new AudioBlock(block, 1));
                for (int k = 0; k < 960; k++) {
                    stereo[2 * (i + k)] = block[k];
                    stereo[2 * (i + k) + 1] = block[k];
                }
            }
            return new AudioClip(stereo);
        }

        void play(Chain chain) {}
    }

    private Panel window;

    @Override
    public void onEnable() {
        Target mine = new Target("Microphone", "microphone", store(), logger());
        Target others = new Target("Other people", "others", store(), logger());
        Trial trial = new Trial() {
            private Sound last;

            @Override
            synchronized void play(Chain chain) {
                Server server = teamSpeak().servers().current().filter(Server::isConnected).orElse(null);
                if (server == null) {
                    problem("Connect to a server first");
                    return;
                }
                problem("");
                if (last != null) {
                    last.stop();
                }
                last = audio().play(server, through(chain));
            }
        };

        // HIGH: after noise cancelling, which wants the voice as it is, and before the soundboard's sounds.
        Rack microphone = new Rack(mine::heard, mine.meter);
        events().subscribe(EditCapturedVoiceDataEvent.class, EventPriority.HIGH, false, e -> {
            AudioBlock block = new AudioBlock(e.samples(), e.channels());
            if (trial.take(block)) {
                block.silence();
                e.setEdited((e.edited() | 1) & ~2);
                return;
            }
            synchronized (microphone) {
                microphone.process(block);
            }
            e.setEdited(e.edited() | 1);
        });
        Map<String, Rack> racks = new ConcurrentHashMap<>();
        events().subscribe(EditPlaybackVoiceDataEvent.class, EventPriority.HIGH, false, e -> {
            if (racks.size() > 500) {
                racks.clear(); // people who left long ago
                logger().debug("Forgot the voices of people who left");
            }
            Rack rack = racks.computeIfAbsent(e.connectionId() + "/" + e.clientID(), k -> new Rack(others::heard, others.meter));
            synchronized (rack) {
                rack.process(new AudioBlock(e.samples(), e.channels()));
            }
        });

        Presets presets = new Presets(store());
        Runnable open = () -> open(mine, others, presets, trial);
        ui().addToolBarButton("Effects", "Effects for your microphone and the voices of others", open);
        hooks().hotkey("open", "Effects: open", open);
        hooks().hotkey("microphone", "Effects: microphone on/off", () -> mine.setOff(!mine.isOff()));
        hooks().hotkey("others", "Effects: other people on/off", () -> others.setOff(!others.isOff()));
    }

    private synchronized void open(Target mine, Target others, Presets presets, Trial trial) {
        if (window == null) {
            window = ui().window("Effects", 560, 640, () -> new RackPanel(mine, others, presets, trial));
        } else {
            window.show();
        }
    }
}
