package com.github.ozanaaslan.ts3jbridge.api.audio;

import com.github.ozanaaslan.ts3jbridge.api.client.Client;
import com.github.ozanaaslan.ts3jbridge.api.client.Server;
import com.github.ozanaaslan.ts3jbridge.api.event.Subscription;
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

    /**
     * Listens to the voices of everybody else without changing them, before any effects. For meters,
     * recordings (ask people first) or speech recognition.
     */
    Subscription listen(VoiceListener listener);

    /** Changes everything you hear, after mixing. */
    Subscription output(AudioEffect effect);

    /** Plays a WAV file that only you hear. */
    LocalSound play(Server server, Path file, boolean loop);

    /** Plays a sound from memory that only you hear, on the playback device of this server. Writes a temporary file, so not for audio threads. */
    Sound play(Server server, AudioClip clip);

    /**
     * Plays a sound into your microphone, so that everybody in your channel hears it. If your
     * microphone is not sending at that moment, only the sound is sent, never what the microphone
     * picks up. This also works while push-to-talk is not pressed. If somebody muted the microphone in
     * TeamSpeak, others hear nothing.
     */
    Sound speak(Server server, AudioClip clip);

    /** Where voices come from on a server connection. */
    Space space(Server server);
}
