package com.github.ozanaaslan.ts3jbridge.api.audio;

/** A sound only you hear. */
public interface LocalSound extends Sound {

    /** Puts the sound at a place in the room, see {@link Space}. */
    LocalSound at(double x, double y, double z);
}
