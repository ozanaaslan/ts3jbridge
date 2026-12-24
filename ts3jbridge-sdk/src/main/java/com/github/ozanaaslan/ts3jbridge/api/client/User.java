package com.github.ozanaaslan.ts3jbridge.api.client;

import com.github.ozanaaslan.ts3jbridge.api.TeamSpeak;
import com.github.ozanaaslan.ts3jbridge.api.event.sdk.ClientNamefromUIDEvent;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Optional;

/**
 * A person, recognised by the unique ID and not by a connection: the same after leaving and coming back, on every
 * server, and also while offline. Get one with {@link TeamSpeak#user(String)}; keep the {@link #uniqueId()} to find
 * the person again after a restart.
 */
public final class User {

    private final TeamSpeak teamSpeak;
    private final String uniqueId;

    public User(TeamSpeak teamSpeak, String uniqueId) {
        this.teamSpeak = teamSpeak;
        this.uniqueId = Objects.requireNonNull(uniqueId, "uniqueId");
    }

    public String uniqueId() {
        return uniqueId;
    }

    /** Friend, blocked, or neither. */
    public Contacts.Relation relation() {
        return teamSpeak.contacts().of(uniqueId);
    }

    public boolean isFriend() {
        return relation() == Contacts.Relation.FRIEND;
    }

    public boolean isBlocked() {
        return relation() == Contacts.Relation.BLOCKED;
    }

    /** Every connection of this person that you can see now, on all your servers. Empty while offline. */
    public List<Client> clients() {
        List<Client> all = new ArrayList<>();
        teamSpeak.servers().connected().forEach(s -> all.addAll(clients(s)));
        return all;
    }

    private List<Client> clients(Server server) {
        List<Client> all = new ArrayList<>();
        for (Client c : server.clients()) {
            try {
                if (uniqueId.equals(c.uniqueId())) {
                    all.add(c);
                }
            } catch (RuntimeException e) {
                // left this moment
            }
        }
        return all;
    }

    public Optional<Client> clientOn(Server server) {
        return clients(server).stream().findFirst();
    }

    public boolean isOnline() {
        return !clients().isEmpty();
    }

    /** The name now, empty while offline. See {@link #lastNicknameOn} for that case. */
    public Optional<String> nickname() {
        for (Client c : clients()) {
            try {
                return Optional.of(c.nickname());
            } catch (RuntimeException e) {
                // left this moment
            }
        }
        return Optional.empty();
    }

    /** Asks the server for the last name it knows, also while the person is offline. Fails if it never saw them. */
    public Action<String> lastNicknameOn(Server server) {
        return ask(server).map(ClientNamefromUIDEvent::clientNickName);
    }

    /** Asks the server for its number of this person, which other server functions need for people who are offline. */
    public Action<Long> databaseIdOn(Server server) {
        return ask(server).map(ClientNamefromUIDEvent::clientDatabaseID);
    }

    private Action<ClientNamefromUIDEvent> ask(Server server) {
        return server.requests().list(server, "look up a person", ClientNamefromUIDEvent.class, e -> uniqueId.equals(e.uniqueClientIdentifier()), e -> e,
                ClientNamefromUIDEvent.class, code -> server.sdk().requestClientNamefromUID(server.id(), uniqueId, code)).map(found -> {
                    if (found.isEmpty()) {
                        throw new IllegalStateException("the server does not know this person");
                    }
                    return found.get(0);
                });
    }

    @Override
    public boolean equals(Object o) {
        return o instanceof User u && u.uniqueId.equals(uniqueId);
    }

    @Override
    public int hashCode() {
        return uniqueId.hashCode();
    }

    @Override
    public String toString() {
        return "User " + uniqueId;
    }
}
