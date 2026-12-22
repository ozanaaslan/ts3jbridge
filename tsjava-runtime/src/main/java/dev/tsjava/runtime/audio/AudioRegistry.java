package dev.tsjava.runtime.audio;

import dev.tsjava.api.TeamSpeak;
import dev.tsjava.api.audio.Audio;
import dev.tsjava.api.audio.AudioBlock;
import dev.tsjava.api.audio.AudioClip;
import dev.tsjava.api.audio.AudioEffect;
import dev.tsjava.api.audio.LocalSound;
import dev.tsjava.api.audio.Sound;
import dev.tsjava.api.audio.Space;
import dev.tsjava.api.client.Client;
import dev.tsjava.api.client.Server;
import dev.tsjava.api.event.EventBus;
import dev.tsjava.api.event.EventPriority;
import dev.tsjava.api.event.Subscription;
import dev.tsjava.api.event.sdk.Custom3dRolloffCalculationClientEvent;
import dev.tsjava.api.event.sdk.EditCapturedVoiceDataEvent;
import dev.tsjava.api.event.sdk.EditMixedPlaybackVoiceDataEvent;
import dev.tsjava.api.event.sdk.EditPlaybackVoiceDataEvent;
import dev.tsjava.api.log.Logger;
import dev.tsjava.api.sdk.Ts3Functions;
import dev.tsjava.api.sdk.Vector3;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArraySet;
import java.util.concurrent.TimeUnit;
import java.util.function.DoubleUnaryOperator;
import java.util.function.Supplier;

/** The {@link Audio} of every module, and what has to be undone when one stops. */
public final class AudioRegistry {

    /** Bits of the "edited" value of captured sound: we changed it / it is sent to the server. */
    static final int EDITED = 1;
    static final int SEND = 2;

    private static final Vector3 ORIGIN = new Vector3(0, 0, 0);
    private static final Vector3 FORWARD = new Vector3(0, 0, 1);
    private static final Vector3 UP = new Vector3(0, 1, 0);

    private final TeamSpeak teamSpeak;
    private final Map<String, OwnedAudio> owners = new ConcurrentHashMap<>();

    public AudioRegistry(TeamSpeak teamSpeak) {
        this.teamSpeak = teamSpeak;
    }

    /** {@code events} is the module's own view of the event bus, so its handlers go away with the module. */
    public Audio forOwner(String owner, EventBus events, Logger logger) {
        OwnedAudio audio = new OwnedAudio(events, logger);
        owners.put(owner, audio);
        return audio;
    }

    public void removeOwner(String owner) {
        OwnedAudio audio = owners.remove(owner);
        if (audio != null) {
            audio.close();
        }
    }

    private Ts3Functions sdk() {
        return teamSpeak.sdk();
    }

    private final class OwnedAudio implements Audio {
        private final EventBus events;
        private final Logger logger;
        private final Set<Sound> sounds = new CopyOnWriteArraySet<>();
        private final Map<Long, OwnedSpace> spaces = new ConcurrentHashMap<>();

        OwnedAudio(EventBus events, Logger logger) {
            this.events = events;
            this.logger = logger;
        }

        void close() {
            sounds.forEach(Sound::stop);
            spaces.values().forEach(OwnedSpace::reset);
        }

        /** Calls into TeamSpeak while cleaning up: the connection may already be gone. */
        private void quietly(Runnable call) {
            try {
                call.run();
            } catch (RuntimeException e) {
                logger.debug("Audio cleanup: {}", e.getMessage());
            }
        }

        // ---- effects -----------------------------------------------------------------

        @Override
        public Subscription microphone(AudioEffect effect) {
            return events.subscribe(EditCapturedVoiceDataEvent.class, e -> {
                synchronized (effect) {
                    effect.process(new AudioBlock(e.samples(), e.channels()));
                }
                e.setEdited(e.edited() | EDITED);
            });
        }

        @Override
        public Subscription voice(Client client, AudioEffect effect) {
            long server = client.server().id();
            int id = client.id();
            return events.subscribe(EditPlaybackVoiceDataEvent.class, e -> {
                if (e.clientID() == id && e.connectionId() == server) {
                    synchronized (effect) {
                        effect.process(new AudioBlock(e.samples(), e.channels()));
                    }
                }
            });
        }

        @Override
        public Subscription voices(Supplier<AudioEffect> effect) {
            Map<String, AudioEffect> perClient = new ConcurrentHashMap<>();
            return events.subscribe(EditPlaybackVoiceDataEvent.class, e -> {
                if (perClient.size() > 500) {
                    perClient.clear(); // clients that left long ago
                }
                AudioEffect mine = perClient.computeIfAbsent(e.connectionId() + "/" + e.clientID(), k -> effect.get());
                synchronized (mine) {
                    mine.process(new AudioBlock(e.samples(), e.channels()));
                }
            });
        }

        @Override
        public Subscription output(AudioEffect effect) {
            return events.subscribe(EditMixedPlaybackVoiceDataEvent.class, e -> {
                synchronized (effect) {
                    effect.process(new AudioBlock(e.samples(), e.channels()));
                }
            });
        }

        // ---- playing -----------------------------------------------------------------

        @Override
        public LocalSound play(Server server, Path file, boolean loop) {
            if (!Files.isRegularFile(file)) {
                throw new IllegalArgumentException("No sound file " + file);
            }
            long handle = sdk().playWaveFileHandle(server.id(), file.toAbsolutePath().toString(), loop ? 1 : 0);
            LocalSound sound = new LocalSound() {
                @Override
                public void stop() {
                    if (sounds.remove(this)) {
                        quietly(() -> sdk().closeWaveFileHandle(server.id(), handle));
                    }
                }

                @Override
                public void setPaused(boolean paused) {
                    sdk().pauseWaveFileHandle(server.id(), handle, paused ? 1 : 0);
                }

                @Override
                public LocalSound at(double x, double y, double z) {
                    sdk().set3DWaveAttributes(server.id(), handle, vector(x, y, z));
                    return this;
                }
            };
            sounds.add(sound);
            return sound;
        }

        @Override
        public Sound speak(Server server, AudioClip clip) {
            Speaking s = new Speaking(server.id(), clip);
            sounds.add(s);
            // After the effects of all modules, which are meant for the voice.
            s.subscription = events.subscribe(EditCapturedVoiceDataEvent.class, EventPriority.HIGHEST, false, s::fill);
            if (s.stopped) {
                s.stop(); // a very short clip was already over
            }
            CompletableFuture.delayedExecutor(2, TimeUnit.SECONDS).execute(() -> {
                if (!s.started && sounds.contains(s)) {
                    logger.warn("The sound is waiting: TeamSpeak is not recording from a microphone on this server");
                }
            });
            return s;
        }

        private final class Speaking implements Sound {
            private final long server;
            private final AudioClip clip;
            private int frame; // audio thread
            private volatile boolean paused;
            private volatile boolean started;
            private volatile boolean stopped;
            private volatile Subscription subscription;

            Speaking(long server, AudioClip clip) {
                this.server = server;
                this.clip = clip;
            }

            void fill(EditCapturedVoiceDataEvent e) {
                if (stopped || paused || e.connectionId() != server) {
                    return;
                }
                started = true;
                short[] out = e.samples();
                int channels = Math.max(1, e.channels());
                if ((e.edited() & SEND) == 0) {
                    // This block was not going to be sent (silence, push-to-talk released): send only the clip.
                    java.util.Arrays.fill(out, (short) 0);
                }
                for (int f = 0; f < out.length / channels && frame < clip.frames(); f++, frame++) {
                    for (int c = 0; c < channels; c++) {
                        out[f * channels + c] = AudioBlock.clip(out[f * channels + c] + clip.sample(frame, c, channels));
                    }
                }
                e.setEdited(e.edited() | EDITED | SEND);
                if (frame >= clip.frames()) {
                    stopped = true;
                    CompletableFuture.runAsync(this::stop); // not on the audio thread
                }
            }

            @Override
            public void stop() {
                stopped = true;
                sounds.remove(this);
                Subscription s = subscription;
                if (s != null) {
                    s.unsubscribe();
                }
            }

            @Override
            public void setPaused(boolean paused) {
                this.paused = paused;
            }
        }

        // ---- space -------------------------------------------------------------------

        @Override
        public Space space(Server server) {
            return spaces.computeIfAbsent(server.id(), OwnedSpace::new);
        }

        private final class OwnedSpace implements Space {
            private final long server;
            private final Set<Integer> placed = new HashSet<>();
            private Vector3 position = ORIGIN;
            private Vector3 forward = FORWARD;
            private boolean moved;
            private Subscription rolloff;

            OwnedSpace(long server) {
                this.server = server;
            }

            @Override
            public synchronized void place(Client client, double x, double y, double z) {
                if (client.server().id() != server) {
                    throw new IllegalArgumentException("The client is on another server");
                }
                sdk().channelset3DAttributes(server, client.id(), vector(x, y, z));
                placed.add(client.id());
            }

            @Override
            public void circle(List<Client> clients, double radius) {
                for (int i = 0; i < clients.size(); i++) {
                    double angle = 2 * Math.PI * i / clients.size();
                    place(clients.get(i), position.x() + Math.sin(angle) * radius, position.y(), position.z() + Math.cos(angle) * radius);
                }
            }

            @Override
            public synchronized void listenAt(double x, double y, double z) {
                position = vector(x, y, z);
                listener();
            }

            @Override
            public synchronized void look(double x, double z) {
                double length = Math.hypot(x, z);
                if (length == 0) {
                    throw new IllegalArgumentException("A direction needs a length");
                }
                forward = vector(x / length, 0, z / length);
                listener();
            }

            private void listener() {
                sdk().systemset3DListenerAttributes(server, position, forward, UP);
                moved = true;
            }

            @Override
            public synchronized void volumeByDistance(DoubleUnaryOperator volume) {
                if (rolloff != null) {
                    rolloff.unsubscribe();
                }
                rolloff = events.subscribe(Custom3dRolloffCalculationClientEvent.class, e -> {
                    if (e.connectionId() == server) {
                        e.setVolume((float) Math.max(0, Math.min(1, volume.applyAsDouble(e.distance()))));
                    }
                });
            }

            @Override
            public synchronized void reset() {
                if (rolloff != null) {
                    rolloff.unsubscribe();
                    rolloff = null;
                }
                for (int client : placed) {
                    quietly(() -> sdk().channelset3DAttributes(server, client, ORIGIN));
                }
                placed.clear();
                position = ORIGIN;
                forward = FORWARD;
                if (moved) {
                    moved = false;
                    quietly(() -> sdk().systemset3DListenerAttributes(server, ORIGIN, FORWARD, UP));
                }
            }
        }
    }

    private static Vector3 vector(double x, double y, double z) {
        return new Vector3((float) x, (float) y, (float) z);
    }
}
