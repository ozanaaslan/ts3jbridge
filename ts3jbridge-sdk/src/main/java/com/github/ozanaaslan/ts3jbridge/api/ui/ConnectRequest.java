package com.github.ozanaaslan.ts3jbridge.api.ui;

/**
 * What the user entered in TeamSpeak's connect dialog, see {@link Ui#onConnect}.
 *
 * @param address      without the scheme, as it was written, for example {@code voice.example.com:9797}
 * @param nickname     may be empty
 * @param password     of the server, may be empty
 * @param privilegeKey may be empty
 * @param newTab       the user chose "In New Tab"
 */
public record ConnectRequest(String address, String nickname, String password, String privilegeKey, boolean newTab) {

    @Override
    public String toString() {
        return "ConnectRequest[" + address + "]"; // passwords do not belong into a log
    }
}
