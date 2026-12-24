package com.github.ozanaaslan.ts3jbridge.api.command;

/** What a chat command does. */
@FunctionalInterface
public interface CommandHandler {

    /**
     * Runs on TeamSpeak's thread, so be quick.
     *
     * @return the answer; null for none. For an {@link com.github.ozanaaslan.ts3jbridge.api.client.Action} only a failure is answered.
     */
    Object run(Command command) throws Exception;
}
