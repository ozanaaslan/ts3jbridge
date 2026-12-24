package com.github.ozanaaslan.ts3jbridge.api.client;

import com.github.ozanaaslan.ts3jbridge.api.event.sdk.NewChannelCreatedEvent;
import com.github.ozanaaslan.ts3jbridge.api.sdk.ChannelProperties;
import com.github.ozanaaslan.ts3jbridge.api.sdk.ChannelPropertiesRare;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Collects changes to a channel, or the settings of a new one, until {@link #save}. From
 * {@link Channel#edit} and {@link Server#newChannel}.
 */
public final class ChannelEdit {

    private final Server server;
    private final Channel channel;
    private final Map<Integer, Object> values = new LinkedHashMap<>();
    private Channel parent;

    /** @param channel null for a new one */
    ChannelEdit(Server server, Channel channel) {
        this.server = server;
        this.channel = channel;
    }

    private ChannelEdit set(int property, Object value) {
        values.put(property, value);
        return this;
    }

    public ChannelEdit name(String name) {
        return set(ChannelProperties.NAME.value(), name);
    }

    public ChannelEdit topic(String topic) {
        return set(ChannelProperties.TOPIC.value(), topic);
    }

    public ChannelEdit description(String description) {
        return set(ChannelProperties.DESCRIPTION.value(), description);
    }

    /** An empty password removes it. */
    public ChannelEdit password(String password) {
        return set(ChannelProperties.PASSWORD.value(), password == null ? "" : password);
    }

    /** How many people fit in; -1 for no limit. */
    public ChannelEdit maxClients(int max) {
        set(ChannelPropertiesRare.FLAG_MAXCLIENTS_UNLIMITED.value(), max < 0 ? 1 : 0);
        return set(ChannelProperties.MAXCLIENTS.value(), max);
    }

    /** From 0 to 10. */
    public ChannelEdit quality(int quality) {
        return set(ChannelProperties.CODEC_QUALITY.value(), quality);
    }

    /** Talk power needed to speak in it. */
    public ChannelEdit neededTalkPower(int power) {
        return set(ChannelPropertiesRare.NEEDED_TALK_POWER.value(), power);
    }

    /** It stays for good. */
    public ChannelEdit permanent() {
        return lifetime(1, 0);
    }

    /** It stays until the server restarts. */
    public ChannelEdit semiPermanent() {
        return lifetime(0, 1);
    }

    /** It disappears when the last person leaves. */
    public ChannelEdit temporary() {
        return lifetime(0, 0);
    }

    private ChannelEdit lifetime(int permanent, int semiPermanent) {
        set(ChannelProperties.FLAG_PERMANENT.value(), permanent);
        return set(ChannelProperties.FLAG_SEMI_PERMANENT.value(), semiPermanent);
    }

    /** Puts it below another channel. */
    public ChannelEdit under(Channel parent) {
        this.parent = parent;
        return this;
    }

    /** Sends everything to the server. The result is the channel. */
    public Action<Channel> save() {
        if (channel != null) {
            Action<Void> saved = values.isEmpty() ? Action.completed(null) : server.requests().run(server, "change channel", code -> {
                apply(channel.id());
                server.sdk().flushChannelUpdates(server.id(), channel.id(), code);
            });
            return (parent == null ? saved : saved.then(x -> server.requests().run(server, "move channel",
                    code -> server.sdk().requestChannelMove(server.id(), channel.id(), parent.id(), 0, code)))).map(x -> channel);
        }
        long under = parent == null ? 0 : parent.id();
        return server.requests().list(server, "create channel", NewChannelCreatedEvent.class,
                e -> e.channelParentID() == under && e.invokerID() == server.self().id(), e -> server.channel(e.channelID()),
                NewChannelCreatedEvent.class, code -> {
                    apply(0); // new channels have the ID 0 until the server made them
                    server.sdk().flushChannelCreation(server.id(), under, code);
                }).map(made -> made.stream().findFirst()
                        .orElseThrow(() -> new ActionException("create channel", "the server did not report the new channel")));
    }

    private void apply(long id) {
        values.forEach((property, value) -> {
            if (value instanceof Integer i) {
                server.sdk().setChannelVariableAsInt(server.id(), id, property, i);
            } else {
                server.sdk().setChannelVariableAsString(server.id(), id, property, (String) value);
            }
        });
    }
}
