package com.github.ozanaaslan.ts3jbridge.runtime.module;

import com.github.ozanaaslan.ts3jbridge.api.TeamSpeak;
import com.github.ozanaaslan.ts3jbridge.api.client.Action;
import com.github.ozanaaslan.ts3jbridge.api.client.Client;
import com.github.ozanaaslan.ts3jbridge.api.client.Server;
import com.github.ozanaaslan.ts3jbridge.api.event.EventBus;
import com.github.ozanaaslan.ts3jbridge.api.event.Subscription;
import com.github.ozanaaslan.ts3jbridge.api.event.sdk.PluginCommandEvent;
import com.github.ozanaaslan.ts3jbridge.api.peer.Peers;
import com.github.ozanaaslan.ts3jbridge.api.sdk.PluginTargetMode;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.Base64;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.concurrent.ThreadLocalRandom;
import java.util.function.BiConsumer;

/**
 * Module messages over TeamSpeak's plugin commands, cut into parts because a command is limited to about
 * 1000 bytes: {@code ts3jbridge1 <module> <message> <part>/<parts> <Base64>}. Parts come from other
 * people's clients, so nothing in them is trusted.
 */
final class PeersImpl implements Peers {

    static final int PART_BYTES = 600;
    private static final int MAX_PARTS = (MAX_BYTES + PART_BYTES - 1) / PART_BYTES;
    private static final int MAX_INCOMPLETE = 50;

    private record Incomplete(String[] parts) {}

    private final String moduleId;
    private final EventBus events;
    private final TeamSpeak teamSpeak;

    PeersImpl(String moduleId, EventBus events, TeamSpeak teamSpeak) {
        this.moduleId = moduleId;
        this.events = events;
        this.teamSpeak = teamSpeak;
    }

    @Override
    public Action<Void> send(String text) {
        Server server = teamSpeak.servers().current().filter(Server::isConnected)
                .orElseThrow(() -> new IllegalStateException("Connect to a server first"));
        return send(server, text, PluginTargetMode.CURRENT_CHANNEL);
    }

    @Override
    public Action<Void> sendToChannel(Server server, String text) {
        return send(server, text, PluginTargetMode.CURRENT_CHANNEL);
    }

    @Override
    public Action<Void> sendToServer(Server server, String text) {
        return send(server, text, PluginTargetMode.SERVER);
    }

    @Override
    public Action<Void> sendTo(Client client, String text) {
        return send(client.server(), text, PluginTargetMode.CLIENT, client);
    }

    private Action<Void> send(Server server, String text, PluginTargetMode target, Client... to) {
        byte[] bytes = text.getBytes(StandardCharsets.UTF_8);
        if (bytes.length > MAX_BYTES) {
            throw new IllegalArgumentException("The message has " + bytes.length + " bytes, only " + MAX_BYTES + " are possible");
        }
        String message = Long.toString(ThreadLocalRandom.current().nextLong(1L << 40), 36);
        int parts = Math.max(1, (bytes.length + PART_BYTES - 1) / PART_BYTES);
        Action<Void> all = Action.completed(null);
        for (int i = 0; i < parts; i++) {
            String part = Base64.getUrlEncoder().withoutPadding().encodeToString(
                    Arrays.copyOfRange(bytes, i * PART_BYTES, Math.min(bytes.length, (i + 1) * PART_BYTES)));
            String command = "ts3jbridge1 " + moduleId + " " + message + " " + (i + 1) + "/" + parts + " " + part;
            all = all.then(x -> server.sendPluginCommand(command, target, to));
        }
        return all;
    }

    @Override
    public Subscription onMessage(BiConsumer<Client, String> handler) {
        Map<String, Incomplete> incomplete = new LinkedHashMap<>();
        return events.subscribe(PluginCommandEvent.class, e -> {
            String text = receive(e, incomplete);
            if (text != null) {
                Server server = teamSpeak.servers().get(e.connectionId());
                if (e.invokerClientID() != server.self().id()) {
                    handler.accept(server.client(e.invokerClientID()), text);
                }
            }
        });
    }

    /** @return the whole message once its last part is there, otherwise null */
    private String receive(PluginCommandEvent e, Map<String, Incomplete> incomplete) {
        String[] words = e.pluginCommand() == null ? new String[0] : e.pluginCommand().split(" ", -1);
        if (words.length != 5 || !words[0].equals("ts3jbridge1") || !words[1].equals(moduleId) || words[2].length() > 20
                || !words[3].matches("\\d{1,3}/\\d{1,3}") || words[4].length() > PART_BYTES * 2) {
            return null;
        }
        int slash = words[3].indexOf('/');
        int part = Integer.parseInt(words[3].substring(0, slash));
        int parts = Integer.parseInt(words[3].substring(slash + 1));
        if (part < 1 || part > parts || parts > MAX_PARTS) {
            return null;
        }
        String[] have;
        synchronized (incomplete) {
            String key = e.connectionId() + " " + e.invokerClientID() + " " + words[2] + " " + parts;
            have = incomplete.computeIfAbsent(key, k -> new Incomplete(new String[parts])).parts;
            have[part - 1] = words[4];
            if (Arrays.stream(have).anyMatch(p -> p == null)) {
                if (incomplete.size() > MAX_INCOMPLETE) {
                    incomplete.remove(incomplete.keySet().iterator().next()); // the oldest never got finished
                }
                return null;
            }
            incomplete.remove(key);
        }
        java.io.ByteArrayOutputStream bytes = new java.io.ByteArrayOutputStream();
        try {
            for (String p : have) {
                bytes.writeBytes(Base64.getUrlDecoder().decode(p));
            }
        } catch (IllegalArgumentException notBase64) {
            return null;
        }
        return bytes.toString(StandardCharsets.UTF_8);
    }
}
