package dev.tsjava.api.audio;

/** A sound that is being played. Ends with the module. */
public interface Sound {

    void stop();

    void setPaused(boolean paused);
}
