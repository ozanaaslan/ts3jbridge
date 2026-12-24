package com.github.ozanaaslan.ts3jbridge.api.command;

import com.github.ozanaaslan.ts3jbridge.api.event.Subscription;

/**
 * Chat commands: a word with an exclamation mark, written in any chat.
 *
 * <pre>{@code
 * commands().add("roll", c -> 1 + new Random().nextInt(c.number(0, 6)));   // !roll 20
 * }</pre>
 */
public interface Commands {

    /** A command only you can use; only you see the answer. The exclamation mark is added if it is missing. */
    Subscription add(String name, CommandHandler handler);

    /** A command for everybody. Others get the answer as a message from you. */
    Subscription addForEveryone(String name, CommandHandler handler);
}
