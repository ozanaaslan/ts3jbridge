package com.github.ozanaaslan.ts3jbridge.runtime.module;

import com.github.ozanaaslan.ts3jbridge.api.TeamSpeak;
import com.github.ozanaaslan.ts3jbridge.api.client.Action;
import com.github.ozanaaslan.ts3jbridge.api.command.Command;
import com.github.ozanaaslan.ts3jbridge.api.command.CommandHandler;
import com.github.ozanaaslan.ts3jbridge.api.command.Commands;
import com.github.ozanaaslan.ts3jbridge.api.event.EventBus;
import com.github.ozanaaslan.ts3jbridge.api.event.Subscription;
import com.github.ozanaaslan.ts3jbridge.api.event.client.MessageReceivedEvent;
import com.github.ozanaaslan.ts3jbridge.api.log.Logger;
import java.util.Arrays;
import java.util.List;

/** Chat commands of one module; its event bus view removes them with the module. */
record CommandsImpl(String moduleName, EventBus events, TeamSpeak teamSpeak, Logger logger) implements Commands {

    @Override
    public Subscription add(String name, CommandHandler handler) {
        return add(name, false, handler);
    }

    @Override
    public Subscription addForEveryone(String name, CommandHandler handler) {
        return add(name, true, handler);
    }

    private Subscription add(String name, boolean everyone, CommandHandler handler) {
        String command = name.startsWith("!") ? name : "!" + name;
        if (!command.matches("!\\S+")) {
            throw new IllegalArgumentException("A command is one word, e.g. add(\"dice\", ...)");
        }
        return events.subscribe(MessageReceivedEvent.class, m -> {
            String[] parts = m.text().strip().split("\\s+", 2);
            if (!parts[0].equalsIgnoreCase(command) || !(m.isOwn() || everyone)) {
                return;
            }
            String text = parts.length < 2 ? "" : parts[1];
            List<String> args = text.isEmpty() ? List.of() : Arrays.asList(text.split("\\s+"));
            try {
                Object answer = handler.run(new Command(m, args, text));
                if (answer instanceof Action<?> action) {
                    action.onError(e -> answer(m, e.getMessage()));
                } else if (answer != null) {
                    answer(m, answer.toString());
                }
            } catch (Exception | LinkageError e) {
                logger.error("Command {} failed", command, e);
                if (m.isOwn()) {
                    answer(m, command + " failed, see the log: " + e);
                }
            }
        });
    }

    /** You see the answer locally, others get a message. */
    private void answer(MessageReceivedEvent m, String text) {
        if (m.isOwn()) {
            teamSpeak.printToCurrentTab("[b]" + moduleName + ":[/b] " + text);
        } else {
            m.reply(text);
        }
    }
}
