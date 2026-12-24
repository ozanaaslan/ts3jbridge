package com.github.ozanaaslan.ts3jbridge.api.widget;

/**
 * Small panels in the info area of the TeamSpeak window (where avatars are shown). The user can
 * move, resize and hide them with "Edit widgets".
 *
 * <p>Widgets are drawn again after their own handlers, when another server tab is chosen, and when
 * somebody joins, leaves or changes the channel. For anything else call {@link Widget#update()}.
 */
public interface Widgets {

    /** @param id stays the same between versions, so that the user's placement is found again */
    Widget add(String id, String title, WidgetContent content);
}
