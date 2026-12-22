package dev.tsjava.api.ui;

/** Sees an event before the client does. Runs on TeamSpeak's UI thread, so it must be quick. */
@FunctionalInterface
public interface EventInterceptor {
    void intercept(InterceptedEvent event) throws Exception;
}
