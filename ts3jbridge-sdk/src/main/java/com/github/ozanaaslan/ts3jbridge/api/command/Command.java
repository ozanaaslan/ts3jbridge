package com.github.ozanaaslan.ts3jbridge.api.command;

import com.github.ozanaaslan.ts3jbridge.api.client.Client;
import com.github.ozanaaslan.ts3jbridge.api.client.Server;
import com.github.ozanaaslan.ts3jbridge.api.event.client.MessageReceivedEvent;
import java.util.List;

/** Somebody used a chat command: who, where, and the words after it. */
public final class Command {

    private final MessageReceivedEvent message;
    private final List<String> args;
    private final String text;

    public Command(MessageReceivedEvent message, List<String> args, String text) {
        this.message = message;
        this.args = List.copyOf(args);
        this.text = text;
    }

    public MessageReceivedEvent message() {
        return message;
    }

    public Server server() {
        return message.server();
    }

    public Client from() {
        return message.from();
    }

    /** Whether you used it yourself. */
    public boolean isOwn() {
        return message.isOwn();
    }

    /** The words after the command. */
    public List<String> args() {
        return args;
    }

    /** A word after the command, counted from 0, or {@code fallback} if there are fewer. */
    public String arg(int index, String fallback) {
        return index < args.size() ? args.get(index) : fallback;
    }

    /** A whole number after the command, or {@code fallback} if it is missing or not a number. */
    public int number(int index, int fallback) {
        try {
            return index < args.size() ? Integer.parseInt(args.get(index)) : fallback;
        } catch (NumberFormatException e) {
            return fallback;
        }
    }

    /** Everything after the command as it was written. */
    public String text() {
        return text;
    }
}
