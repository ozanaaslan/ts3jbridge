package com.github.ozanaaslan.ts3jbridge.api.widget;

import com.github.ozanaaslan.ts3jbridge.api.client.Server;

/** Describes what a widget shows right now. Called again whenever it may have changed. */
@FunctionalInterface
public interface WidgetContent {

    /** @param server the server tab in front, or null if there is none or it is not connected */
    Element show(Server server) throws Exception;
}
