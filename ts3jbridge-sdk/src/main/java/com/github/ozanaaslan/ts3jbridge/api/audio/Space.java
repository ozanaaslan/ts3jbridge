package com.github.ozanaaslan.ts3jbridge.api.audio;

import com.github.ozanaaslan.ts3jbridge.api.client.Client;
import java.util.List;
import java.util.function.DoubleUnaryOperator;

/**
 * Where voices come from, for one server connection and only for you. You start at 0, 0, 0 looking
 * along z; x is to the side, y is up. Everything is put back when the module stops.
 */
public interface Space {

    /** Moves a client's voice to a place. */
    void place(Client client, double x, double y, double z);

    /** Spreads clients in a circle around you, the first one in front. */
    void circle(List<Client> clients, double radius);

    /** Moves you. */
    void listenAt(double x, double y, double z);

    /** Turns you to look in a direction along the ground. */
    void look(double x, double z);

    /** How loud a voice is (0 to 1) at a distance, instead of TeamSpeak's own rule. */
    void volumeByDistance(DoubleUnaryOperator volume);

    /** Everyone back to the normal place. */
    void reset();
}
