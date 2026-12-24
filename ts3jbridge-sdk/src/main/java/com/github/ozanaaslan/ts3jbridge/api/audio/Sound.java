package com.github.ozanaaslan.ts3jbridge.api.audio;

/** A sound that is being played. Ends with the module. */
public interface Sound {

    void stop();

    void setPaused(boolean paused);

    /** False as soon as the sound is over or stopped. A file that TeamSpeak plays itself counts until it is stopped. */
    boolean isPlaying();
}
