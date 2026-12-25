package com.github.ozanaaslan.ts3jbridge.api.ui;

import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.function.BiConsumer;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.function.Predicate;

/**
 * A tab next to the servers that looks and works like one: the tree with TeamSpeak's own icons, the information about
 * what is selected beside it, and the chat below, for connections that are not TeamSpeak's.
 *
 * <p>While it is in front, the field under the chat and the toolbar's buttons for the microphone and the speakers belong
 * to it. All texts are plain, never HTML. Every method may be called from any thread; handlers run on TeamSpeak's UI
 * thread and must return quickly.
 */
public interface ServerPage {

    /** From the icon pack that the user has chosen. */
    enum Icon {
        SERVER,
        CHANNEL,
        SILENT,
        TALKING,
        MICROPHONE_MUTED,
        SPEAKERS_MUTED,
        AWAY,
        /** A channel with a password. */
        CHANNEL_LOCKED,
        CHANNEL_FULL,
        /** Only for writing. */
        CHANNEL_TEXT,
        /** No icon. The text is the name of a spacer as in TeamSpeak, such as "[cspacer1]Team" or "[*spacer2]=". */
        SPACER
    }

    /** The colour of a line about something that happened. */
    enum Tone {
        NORMAL,
        GOOD,
        BAD
    }

    /** The colour of a value in the information, as in TeamSpeak's own. */
    enum Mark {
        NORMAL,
        /** Properties, such as those of a channel. */
        HIGHLIGHT,
        IMPORTANT
    }

    /**
     * A line below a name in the information, such as a group.
     *
     * @param picture in front of it, or null
     * @param icon    otherwise the name of one in TeamSpeak's icon pack, such as {@code input_muted}, or empty
     */
    record Line(Path picture, String icon, String text) {}

    /**
     * Something about a row that is shown beside the tree while it is selected.
     *
     * @param name  may be empty if there are lines
     * @param lines instead of the value, each below the other; else empty
     */
    record Detail(String name, String value, Mark mark, List<Line> lines) {
        /** Some room between two of them. */
        public static final Detail GAP = new Detail("", "", Mark.NORMAL, List.of());

        public static Detail of(String name, String value) {
            return new Detail(name, value, Mark.NORMAL, List.of());
        }

        public static Detail of(String name, String value, Mark mark) {
            return new Detail(name, value, mark, List.of());
        }

        public static Detail list(String name, List<Line> lines) {
            return new Detail(name, String.join(", ", lines.stream().map(Line::text).toList()), Mark.NORMAL, List.copyOf(lines));
        }
    }

    /**
     * A line of the tree.
     *
     * @param id    of your choice, different for each row
     * @param depth 0 for the server, 1 for its channels, and so on; at most one more than the row above
     * @param bold  as for the user themself
     * @param info  what is shown beside the tree while it is selected, in this order
     * @param picture shown below them, such as an avatar; null for none
     * @param description shown below that, with BB code as in TeamSpeak and simple HTML; empty for none
     * @param icons small pictures at the end of the line, such as those of groups
     */
    record Row(String id, int depth, Icon icon, String text, boolean bold, List<Detail> info, Path picture, String description, List<Path> icons) {
        public Row(String id, int depth, Icon icon, String text, boolean bold, List<Detail> info, Path picture, String description) {
            this(id, depth, icon, text, bold, info, picture, description, List.of());
        }

        public Row(String id, int depth, Icon icon, String text, boolean bold, List<Detail> info) {
            this(id, depth, icon, text, bold, info, null, "");
        }

        /** With names and values. */
        public Row(String id, int depth, Icon icon, String text, boolean bold, Map<String, String> info) {
            this(id, depth, icon, text, bold, info.entrySet().stream().map(e -> Detail.of(e.getKey(), e.getValue())).toList());
        }

        /** The value with this name in the information, or null. */
        public String info(String name) {
            return info.stream().filter(d -> !name.isEmpty() && d.name().equals(name)).map(Detail::value).findFirst().orElse(null);
        }
    }

    /**
     * An entry of a context menu. With entries in {@code more} it is a menu itself.
     *
     * @param icon the name of one in TeamSpeak's icon pack, such as {@code channel_create} or {@code poke}, or empty
     */
    record Item(String text, String icon, boolean checked, Runnable action, List<Item> more) {
        /** A line between groups of entries. */
        public static final Item LINE = of("", () -> { });

        public static Item of(String text, Runnable action) {
            return new Item(text, "", false, action, List.of());
        }

        public static Item check(String text, boolean checked, Runnable action) {
            return new Item(text, "", checked, action, List.of());
        }

        public static Item menu(String text, List<Item> more) {
            return new Item(text, "", false, () -> { }, more);
        }

        public Item icon(String name) {
            return new Item(text, name, checked, action, more);
        }
    }

    /** Brings the tab to the front. */
    ServerPage show();

    /** Whether the user sees this tab now, and not that of a server. */
    default boolean isInFront() {
        return false;
    }

    ServerPage setTitle(String title);

    /**
     * A picture above the information, such as the banner of the server; made smaller if there is less room.
     *
     * @param picture null for none
     * @param link the web address a click opens, or empty
     */
    ServerPage setBanner(Path picture, String link);

    /** The whole tree. Only what is different changes, so this may be called often. */
    ServerPage setRows(List<Row> rows);

    /**
     * One more tab of the chat, or another title for one that is there. The first tab has the ID "" and the title of the
     * page, and is always there. Private ones, with the icon of a person, can be closed by the user.
     *
     * @param front whether it comes to the front
     */
    ServerPage openChat(String chat, Icon icon, String title, boolean front);

    ServerPage closeChat(String chat);

    /** Whether it has a tab now; the user can close all but that of the server. */
    default boolean hasChat(String chat) {
        return false;
    }

    /** Gets the ID of the tab of the chat in front whenever that changes. */
    ServerPage onChat(Consumer<String> handler);

    /** A line in the first tab of the chat about something that happened; what is bad is also in the one in front. */
    ServerPage event(Tone tone, String text);

    /** A message in this tab of the chat. If it is not the user's own and nobody sees it, the tabs are marked. */
    ServerPage message(String chat, String name, boolean own, String text);

    /**
     * A message from before.
     *
     * @param time in milliseconds since 1970
     */
    record Earlier(long time, String name, String text) {}

    /** Puts messages above all others in a chat, the oldest first. What the user is reading stays where it is. */
    ServerPage earlier(String chat, List<Earlier> messages);

    /** Runs when the user has scrolled to the top of a chat, for {@link #earlier}. */
    ServerPage onTop(Consumer<String> handler);

    /** Takes everything out of a chat. */
    ServerPage clear(String chat);

    /** In the first tab of the chat. */
    default ServerPage message(String name, boolean own, String text) {
        return message("", name, own, text);
    }

    /** A small picture in the chat, from a file that this computer made. A click opens the link. */
    ServerPage picture(String chat, Path picture, String link);

    /** Gets a click on a link in the chat, and opens it itself if it returns true. Otherwise the browser does. */
    ServerPage onLink(Predicate<String> handler);

    /** Gets the tab of the chat in front, and what the user writes. Without a handler the text stays in the field. */
    ServerPage onSend(BiConsumer<String, String> handler);

    /**
     * Gets the tab of the chat in front, and files that the user drops on it or pastes into the field (a picture as a
     * temporary PNG file).
     */
    ServerPage onFiles(BiConsumer<String, List<Path>> handler);

    /** A small button beside the tabs of the chat, like {@link ChatArea#button}. There is room for one. */
    UiAction button(String text, String toolTip, Runnable onClick);

    /**
     * A local HTML file over the text of the chat, like {@link ChatArea#cover}. One for all tabs of this page.
     *
     * @throws UnsupportedOperationException if {@link Ui#hasBrowser()} is false
     */
    WebPanel cover(Path page);

    /** In place of a row: the tab itself. */
    String TAB = "tab";

    /**
     * Gives the entries for a right click on the row with this ID, on an empty place (then the ID is empty), or on the tab
     * ({@link #TAB}). The tab's menu ends with "Close" and "Close All Tabs but This" by itself; "Close" calls {@link #onClose}.
     */
    ServerPage onMenu(Function<String, List<Item>> entries);

    /** Gets the ID of a row that is double-clicked, as people do to switch the channel. */
    ServerPage onActivate(Consumer<String> handler);

    /** Gets the IDs of a row that was dragged with the mouse and of the one where it was let go. */
    ServerPage onDrag(BiConsumer<String, String> handler);

    /** Gets a press on the toolbar's microphone button (false) or speaker button (true) while this tab is in front. */
    ServerPage onMuteButton(Consumer<Boolean> speakers);

    /** How these two buttons look while this tab is in front. */
    ServerPage setMuted(boolean microphone, boolean speakers);

    /** The user closes the tab with the middle mouse button. It stays until {@link #remove}. */
    ServerPage onClose(Runnable handler);

    void remove();
}
