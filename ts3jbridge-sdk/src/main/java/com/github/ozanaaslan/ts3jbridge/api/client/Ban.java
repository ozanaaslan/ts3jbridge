package com.github.ozanaaslan.ts3jbridge.api.client;

import com.github.ozanaaslan.ts3jbridge.api.event.sdk.BanListEvent;
import java.time.Instant;
import java.util.List;
import java.util.stream.Stream;

/**
 * One entry of the ban list, from {@link Server#bans}. A ban matches an IP address, a name or a
 * unique ID; the others are empty.
 *
 * @param seconds how long it lasts from {@code created} on, 0 for ever
 */
public record Ban(Server server, long id, String ip, String name, String uniqueId, String lastNickname, String reason, String byName,
                  Instant created, long seconds) {

    private static final int PAGE = 100;

    /** Lifts this ban. */
    public Action<Void> remove() {
        return server.requests().run(server, "remove ban", code -> server.sdk().bandel(server.id(), id, code));
    }

    /** The server sends long lists in pieces. */
    static Action<List<Ban>> list(Server server, long start) {
        return server.requests().list(server, "list bans", BanListEvent.class, e -> true,
                e -> new Ban(server, e.banid(), e.ip(), e.name(), e.uid(), e.lastNickName(), e.reason(), e.invokerName(),
                        Instant.ofEpochSecond(e.creationTime()), e.durationTime()), null,
                code -> server.sdk().requestBanList(server.id(), start, PAGE, code)).then(page -> page.size() != PAGE
                        ? Action.completed(page)
                        : list(server, start + PAGE).map(rest -> Stream.concat(page.stream(), rest.stream()).toList()));
    }
}
