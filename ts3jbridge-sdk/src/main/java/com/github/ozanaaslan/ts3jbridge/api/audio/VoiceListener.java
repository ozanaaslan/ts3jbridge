package com.github.ozanaaslan.ts3jbridge.api.audio;

import com.github.ozanaaslan.ts3jbridge.api.client.Client;

/** Gets what somebody says, piece by piece. See {@link Audio#listen}. */
@FunctionalInterface
public interface VoiceListener {

    /** Runs on TeamSpeak's audio thread: copy what you need and return at once. The block must not be changed. */
    void heard(Client client, AudioBlock block);
}
