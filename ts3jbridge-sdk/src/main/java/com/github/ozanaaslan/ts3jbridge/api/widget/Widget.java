package com.github.ozanaaslan.ts3jbridge.api.widget;

/** A widget in the info area. Goes away with its module; the user's placement is remembered. */
public interface Widget {

    /** Draws the widget again soon. Not needed after its own handlers. */
    void update();

    /** Also draws it again every so many seconds (at least 0.2); 0 stops that. */
    Widget updateEvery(double seconds);

    void remove();
}
