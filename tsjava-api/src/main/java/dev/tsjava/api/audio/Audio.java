package dev.tsjava.api.audio;

import dev.tsjava.api.client.Client;
import dev.tsjava.api.client.Server;
import dev.tsjava.api.event.Subscription;
import java.nio.file.Path;
import java.util.function.Supplier;

/** Changing and playing sound. Everything a module starts here ends with the module. */
public interface Audio {

    /** Changes your voice before it is sent to others. */
    Subscription microphone(AudioEffect effect);

    /** Changes one client's voice, only for you. */
    Subscription voice(Client client, AudioEffect effect);

    /** Changes the voice of everybody else, only for you. The supplier makes a new effect for each client. */
    Subscription voices(Supplier<AudioEffect> effect);

    /** Changes everything you hear, after mixing. */
    Subscription output(AudioEffect effect);

    /** Plays a WAV file that only you hear. */
    LocalSound play(Server server, Path file, boolean loop);

    /**
     * Plays a sound into your microphone, so that everybody in your channel hears it. If your
     * microphone is not sending at that moment, only the sound is sent, never what the microphone
     * picks up.
     */
    Sound speak(Server server, AudioClip clip);

    /** Where voices come from on a server connection. */
    Space space(Server server);
}
