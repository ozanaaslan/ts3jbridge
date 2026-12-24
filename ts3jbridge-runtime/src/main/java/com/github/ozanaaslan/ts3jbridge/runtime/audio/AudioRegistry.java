package com.github.ozanaaslan.ts3jbridge.runtime.audio;

import com.github.ozanaaslan.ts3jbridge.api.TeamSpeak;
import com.github.ozanaaslan.ts3jbridge.api.audio.Audio;
import com.github.ozanaaslan.ts3jbridge.api.audio.AudioBlock;
import com.github.ozanaaslan.ts3jbridge.api.audio.AudioClip;
import com.github.ozanaaslan.ts3jbridge.api.audio.AudioEffect;
import com.github.ozanaaslan.ts3jbridge.api.audio.LocalSound;
import com.github.ozanaaslan.ts3jbridge.api.audio.Sound;
import com.github.ozanaaslan.ts3jbridge.api.audio.Space;
import com.github.ozanaaslan.ts3jbridge.api.audio.VoiceListener;
import com.github.ozanaaslan.ts3jbridge.api.client.Client;
import com.github.ozanaaslan.ts3jbridge.api.client.Server;
import com.github.ozanaaslan.ts3jbridge.api.event.EventBus;
import com.github.ozanaaslan.ts3jbridge.api.event.EventPriority;
import com.github.ozanaaslan.ts3jbridge.api.event.Subscription;
import com.github.ozanaaslan.ts3jbridge.api.event.sdk.Custom3dRolloffCalculationClientEvent;
import com.github.ozanaaslan.ts3jbridge.api.event.sdk.EditCapturedVoiceDataEvent;
import com.github.ozanaaslan.ts3jbridge.api.event.sdk.EditMixedPlaybackVoiceDataEvent;
import com.github.ozanaaslan.ts3jbridge.api.event.sdk.EditPlaybackVoiceDataEvent;
import com.github.ozanaaslan.ts3jbridge.api.log.Logger;
import com.github.ozanaaslan.ts3jbridge.api.sdk.ClientProperties;
import com.github.ozanaaslan.ts3jbridge.api.sdk.InputDeactivationStatus;
import com.github.ozanaaslan.ts3jbridge.api.sdk.Ts3Functions;
import com.github.ozanaaslan.ts3jbridge.api.sdk.Vector3;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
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
import java.util.function.IntPredicate;
import java.util.function.Supplier;
import javax.sound.sampled.AudioFileFormat;
import javax.sound.sampled.AudioFormat;
import javax.sound.sampled.AudioInputStream;
import javax.sound.sampled.AudioSystem;

/** The {@link Audio} of every module, and what has to be undone when one stops. */
public final class AudioRegistry {

    /** Bits of the "edited" value of captured sound: we changed it / it is sent to the server. */
    static final int EDITED = 1;
    static final int SEND = 2;

    private static final Vector3 ORIGIN = new Vector3(0, 0, 0);
    private static final Vector3 FORWARD = new Vector3(0, 0, 1);
    private static final Vector3 UP = new Vector3(0, 1, 0);

    private final TeamSpeak teamSpeak;
    private final EventBus own;
    private final Map<String, OwnedAudio> owners = new ConcurrentHashMap<>();
    private final Map<Long, OpenMicrophone> microphones = new ConcurrentHashMap<>();

    /** @param own the runtime's view of the event bus, for what has to go on for a moment after a module stopped */
    public AudioRegistry(TeamSpeak teamSpeak, EventBus own) {
        this.teamSpeak = teamSpeak;
        this.own = own;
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

    private static void writeWav(AudioClip clip, Path file) throws IOException {
        ByteBuffer data = ByteBuffer.allocate(clip.frames() * 4).order(ByteOrder.LITTLE_ENDIAN);
        for (int f = 0; f < clip.frames(); f++) {
            data.putShort(AudioBlock.clip(clip.sample(f, 0, 2)));
            data.putShort(AudioBlock.clip(clip.sample(f, 1, 2)));
        }
        AudioFormat format = new AudioFormat(AudioBlock.SAMPLE_RATE, 16, 2, true, false);
        try (AudioInputStream in = new AudioInputStream(new ByteArrayInputStream(data.array()), format, clip.frames())) {
            AudioSystem.write(in, AudioFileFormat.Type.WAVE, file.toFile());
        }
    }

    private void transmit(long server, boolean on) {
        sdk().setClientSelfVariableAsInt(server, ClientProperties.INPUT_DEACTIVATED.value(),
                (on ? InputDeactivationStatus.ACTIVE : InputDeactivationStatus.DEACTIVATED).value());
        sdk().flushClientSelfUpdates(server, null);
    }

    /** A microphone that sends only because sounds are playing. The last one closes it again. */
    private final class OpenMicrophone {
        final Set<Sound> users = ConcurrentHashMap.newKeySet();
        volatile boolean closed;
        private EditCapturedVoiceDataEvent silenced;

        /** Takes the voice out, once for each block: another sound may already have added itself. */
        synchronized void silence(EditCapturedVoiceDataEvent e) {
            if (silenced != e) {
                silenced = e;
                java.util.Arrays.fill(e.samples(), (short) 0);
                e.setEdited(e.edited() | EDITED);
            }
        }

        boolean closeIfUnused() {
            boolean[] result = new boolean[1];
            microphones.values().removeIf(m -> {
                if (m == this && users.isEmpty() && !closed) {
                    closed = true;
                    result[0] = true;
                }
                return m.closed;
            });
            return result[0];
        }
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
        public Subscription listen(VoiceListener listener) {
            return events.subscribe(EditPlaybackVoiceDataEvent.class, EventPriority.LOWEST, false, e ->
                    listener.heard(teamSpeak.servers().get(e.connectionId()).client(e.clientID()), new AudioBlock(e.samples(), e.channels())));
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
                public boolean isPlaying() {
                    return sounds.contains(this);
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
        public Sound play(Server server, AudioClip clip) {
            return new Hearing(server, clip);
        }

        @Override
        public Sound speak(Server server, AudioClip clip) {
            Speaking s = new Speaking(server.id(), clip);
            s.keepOpen();
            // After the effects of all modules, which are meant for the voice.
            Subscription fill = events.subscribe(EditCapturedVoiceDataEvent.class, EventPriority.HIGHEST, false, s::fill);
            // Before all others: what nobody pressed push-to-talk for is not for the effects of modules either.
            // Not the module's own handler: when the module stops, its handlers go before the microphone is closed.
            Subscription hide = own.subscribe(EditCapturedVoiceDataEvent.class, EventPriority.LOWEST, false, s::hide);
            s.start(() -> {
                fill.unsubscribe();
                hide.unsubscribe();
            });
            CompletableFuture.delayedExecutor(2, TimeUnit.SECONDS).execute(() -> {
                if (!s.started && s.isPlaying()) {
                    logger.warn("The sound is waiting: TeamSpeak is not recording from a microphone on this server");
                }
            });
            return s;
        }

        /** A clip on its way into TeamSpeak's sound. */
        private abstract class Playing implements Sound {
            final long server;
            final AudioClip clip;
            private int frame; // audio thread
            volatile boolean paused;
            volatile boolean stopped;
            private Subscription subscription;

            Playing(long server, AudioClip clip) {
                this.server = server;
                this.clip = clip;
                sounds.add(this);
            }

            synchronized void start(Subscription subscription) {
                this.subscription = subscription;
                if (stopped) {
                    ended(); // a very short clip was already over
                }
            }

            /** Adds the next piece of the clip. {@code keep} tells for each channel whether it holds sound already. */
            void mix(short[] out, int channels, IntPredicate keep) {
                for (int c = 0; c < channels; c++) {
                    if (!keep.test(c)) {
                        for (int i = c; i < out.length; i += channels) {
                            out[i] = 0;
                        }
                    }
                }
                for (int f = 0; f < out.length / channels && frame < clip.frames(); f++, frame++) {
                    for (int c = 0; c < channels; c++) {
                        out[f * channels + c] = AudioBlock.clip(out[f * channels + c] + clip.sample(frame, c, channels));
                    }
                }
                if (frame >= clip.frames()) {
                    CompletableFuture.runAsync(this::stop); // not on the audio thread
                    stopped = true;
                }
            }

            @Override
            public final void stop() {
                stopped = true;
                if (sounds.remove(this)) {
                    ended();
                }
            }

            /** Lets go of everything; may run twice. */
            synchronized void ended() {
                if (subscription != null) {
                    subscription.unsubscribe();
                }
            }

            @Override
            public final void setPaused(boolean paused) {
                this.paused = paused;
            }

            @Override
            public final boolean isPlaying() {
                return !stopped;
            }
        }

        /**
         * Played by TeamSpeak itself from a temporary file. Mixing it into the playback would be silent
         * while nobody talks: TeamSpeak mixes only when there is something to play.
         */
        private final class Hearing implements Sound {
            private final Path file;
            private final LocalSound sound;
            private double left; // seconds
            private long since = System.nanoTime();
            private boolean paused;
            private int plan;

            Hearing(Server server, AudioClip clip) {
                left = clip.seconds();
                try {
                    file = Files.createTempFile("ts3jbridge-sound", ".wav");
                    try {
                        writeWav(clip, file);
                        sound = play(server, file, false);
                    } catch (IOException | RuntimeException e) {
                        Files.deleteIfExists(file);
                        throw e;
                    }
                } catch (IOException e) {
                    throw new UncheckedIOException("The sound could not be prepared", e);
                }
                sounds.remove(sound);
                sounds.add(this);
                planEnd();
            }

            private synchronized void planEnd() {
                int mine = ++plan;
                since = System.nanoTime();
                // A little later than calculated: TeamSpeak needs a moment to start.
                CompletableFuture.delayedExecutor((long) (left * 1000) + 500, TimeUnit.MILLISECONDS).execute(() -> {
                    synchronized (this) {
                        if (mine != plan) {
                            return;
                        }
                    }
                    stop();
                });
            }

            @Override
            public void stop() {
                if (sounds.remove(this)) {
                    sounds.add(sound); // it closes only what is listed
                    sound.stop();
                    deleteLater(5);
                }
            }

            /** TeamSpeak may keep the file open for a moment. */
            private void deleteLater(int tries) {
                try {
                    Files.deleteIfExists(file);
                } catch (IOException stillOpen) {
                    if (tries > 0) {
                        CompletableFuture.delayedExecutor(500, TimeUnit.MILLISECONDS).execute(() -> deleteLater(tries - 1));
                    } else {
                        file.toFile().deleteOnExit();
                    }
                }
            }

            @Override
            public synchronized void setPaused(boolean paused) {
                if (paused == this.paused || !isPlaying()) {
                    return;
                }
                this.paused = paused;
                sound.setPaused(paused);
                if (paused) {
                    plan++;
                    left = Math.max(0, left - (System.nanoTime() - since) / 1e9);
                } else {
                    planEnd();
                }
            }

            @Override
            public boolean isPlaying() {
                return sounds.contains(this);
            }
        }

        private final class Speaking extends Playing {
            private volatile boolean started;
            private volatile OpenMicrophone open;

            Speaking(long server, AudioClip clip) {
                super(server, clip);
            }

            /** Checks for push-to-talk again and again: the user may press and release the key meanwhile. */
            private void keepOpen() {
                if (stopped) {
                    return;
                }
                quietly(() -> {
                    boolean pressed = sdk().getClientSelfVariableAsInt(server, ClientProperties.INPUT_DEACTIVATED.value()) == InputDeactivationStatus.ACTIVE.value();
                    if (!pressed || microphones.containsKey(server)) {
                        synchronized (this) {
                            if (stopped) {
                                return;
                            }
                            if (open == null) {
                                open = openMicrophone(server);
                            }
                        }
                        if (!pressed) {
                            transmit(server, true);
                        }
                    }
                });
                CompletableFuture.delayedExecutor(200, TimeUnit.MILLISECONDS).execute(this::keepOpen);
            }

            /** The microphone may be open only for the sound: nobody pressed push-to-talk. */
            void hide(EditCapturedVoiceDataEvent e) {
                OpenMicrophone mine = open;
                if (mine != null && e.connectionId() == server) {
                    mine.silence(e);
                }
            }

            void fill(EditCapturedVoiceDataEvent e) {
                if (e.connectionId() != server) {
                    return;
                }
                hide(e); // it may have been opened a moment ago
                if (stopped || paused) {
                    return;
                }
                started = true;
                // A block that was not going to be sent (silence, push-to-talk released) carries only the clip.
                boolean sent = (e.edited() & SEND) != 0;
                mix(e.samples(), Math.max(1, e.channels()), c -> sent);
                e.setEdited(e.edited() | EDITED | SEND);
            }

            @Override
            synchronized void ended() {
                OpenMicrophone mine = open;
                if (mine == null) {
                    super.ended();
                } else if (mine.users.remove(this)) {
                    if (mine.closeIfUnused()) {
                        quietly(() -> transmit(server, false));
                    }
                    // Blocks recorded before TeamSpeak has closed the microphone must stay silent, too.
                    CompletableFuture.delayedExecutor(300, TimeUnit.MILLISECONDS).execute(super::ended);
                }
            }

            private OpenMicrophone openMicrophone(long server) {
                return microphones.compute(server, (id, now) -> {
                    OpenMicrophone m = now == null || now.closed ? new OpenMicrophone() : now;
                    m.users.add(this);
                    return m;
                });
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
