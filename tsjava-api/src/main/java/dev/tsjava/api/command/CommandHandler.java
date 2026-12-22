package dev.tsjava.api.command;

/** What a chat command does. */
@FunctionalInterface
public interface CommandHandler {

    /**
     * Runs on TeamSpeak's thread, so be quick.
     *
     * @return the answer; null for none. For an {@link dev.tsjava.api.client.Action} only a failure is answered.
     */
    Object run(Command command) throws Exception;
}
