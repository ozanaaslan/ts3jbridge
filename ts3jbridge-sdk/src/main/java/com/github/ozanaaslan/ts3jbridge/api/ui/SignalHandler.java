package com.github.ozanaaslan.ts3jbridge.api.ui;

/** Receives emissions of a client signal (see {@link ClientObjects#onSignal}); runs on TeamSpeak's UI thread. */
@FunctionalInterface
public interface SignalHandler {
    void handle(SignalEvent event) throws Exception;
}
