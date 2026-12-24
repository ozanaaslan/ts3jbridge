package com.github.ozanaaslan.ts3jbridge.api.ui;

/**
 * A click on a link in TeamSpeak, see {@link Ui#onLink}.
 *
 * @param address  the whole one, for example {@code shadow://voice.example.com}; written by a stranger
 * @param uniqueId of the person who wrote the message with the link, or empty if the link is somewhere else or its writer is not known
 */
public record LinkClick(String address, String uniqueId) {}
