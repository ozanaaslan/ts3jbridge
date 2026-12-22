package dev.tsjava.api.event.client;

import dev.tsjava.api.client.Client;

/** Someone (maybe you) started or stopped talking. Fires often: keep handlers short. */
public final class TalkingChangedEvent extends ServerEvent {

    private final Client client;
    private final boolean talking;
    private final boolean whisper;

    public TalkingChangedEvent(Client client, boolean talking, boolean whisper) {
        super(client.server());
        this.client = client;
        this.talking = talking;
        this.whisper = whisper;
    }

    public Client client() {
        return client;
    }

    public boolean isTalking() {
        return talking;
    }

    /** Whether you receive this as a whisper. */
    public boolean isWhisper() {
        return whisper;
    }
}
