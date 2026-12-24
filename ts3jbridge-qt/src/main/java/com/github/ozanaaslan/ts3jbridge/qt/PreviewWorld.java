package com.github.ozanaaslan.ts3jbridge.qt;

import com.github.ozanaaslan.ts3jbridge.api.TeamSpeak;
import com.github.ozanaaslan.ts3jbridge.api.sdk.ChannelProperties;
import com.github.ozanaaslan.ts3jbridge.api.sdk.ClientProperties;
import com.github.ozanaaslan.ts3jbridge.api.sdk.ConnectStatus;
import com.github.ozanaaslan.ts3jbridge.api.sdk.Ts3Functions;
import com.github.ozanaaslan.ts3jbridge.api.sdk.VirtualServerProperties;
import java.lang.reflect.Method;
import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.BiConsumer;
import java.util.function.Consumer;

/** An invented server with a few people, for {@link Preview}. SDK functions it does not know do nothing. */
final class PreviewWorld implements TeamSpeak {

    static final long SERVER = 1;
    static final int ME = Integer.getInteger("preview.me", 1); // two previews with -Dpreview.link=<port> are two people of one server

    private static final class Person {
        private String name;
        private long channel;

        Person(String name, long channel) {
            this.name = name;
            this.channel = channel;
        }
    }

    interface Moved {
        void moved(int client, long from, long to);
    }

    private final Map<Long, String> channels = new LinkedHashMap<>();
    private final Map<Integer, Person> people = new LinkedHashMap<>();
    private final Ts3Functions sdk = (Ts3Functions) Proxy.newProxyInstance(Ts3Functions.class.getClassLoader(),
            new Class<?>[] {Ts3Functions.class}, (proxy, method, args) -> call(method, args));
    private final Consumer<String> chat;
    private Moved moved = (client, from, to) -> { };
    private BiConsumer<String, String> sent = (kind, text) -> { };

    PreviewWorld(Consumer<String> chat) {
        this.chat = chat;
        channels.put(1L, "Lobby");
        channels.put(2L, "Games");
        channels.put(3L, "Music");
        people.put(1, new Person("Alex", 1));
        people.put(2, new Person("Anna", 1));
        people.put(3, new Person("Ben", 1));
        people.put(4, new Person("Chris", 2));
        people.get(ME).name = "You";
    }

    /** What goes to the other preview: "command", "private" or "channel", and the text. */
    void onSend(BiConsumer<String, String> listener) {
        sent = listener;
    }

    void onMoved(Moved listener) {
        moved = listener;
    }

    synchronized String name(int client) {
        Person p = people.get(client);
        return p == null ? "" : p.name;
    }

    /** The channel tree as text lines. */
    synchronized List<String> tree() {
        List<String> lines = new ArrayList<>();
        channels.forEach((id, name) -> {
            lines.add(name);
            people.values().stream().filter(p -> p.channel == id).forEach(p -> lines.add("      " + p.name));
        });
        return lines;
    }

    /** Somebody comes or goes, to see how modules react. */
    void visitor() {
        int id = 5;
        long from;
        long to;
        synchronized (this) {
            Person p = people.get(id);
            from = p == null ? 0 : p.channel;
            to = p == null ? people.get(ME).channel : 0;
            if (p == null) {
                people.put(id, new Person("Dana", to));
            } else {
                people.remove(id);
            }
        }
        moved.moved(id, from, to);
    }

    private void move(int client, long to) {
        long from;
        synchronized (this) {
            Person p = people.get(client);
            if (p == null || !channels.containsKey(to)) {
                return;
            }
            from = p.channel;
            p.channel = to;
        }
        moved.moved(client, from, to);
    }

    private Object call(Method method, Object[] a) {
        switch (method.getName()) {
            case "requestClientMove" -> {
                move((Integer) a[1], (Long) a[2]);
                return null;
            }
            case "playWaveFile" -> {
                chat.accept("[i]Sound: " + java.nio.file.Path.of((String) a[1]).getFileName() + "[/i]");
                return null;
            }
            case "sendPluginCommand" -> {
                sent.accept("command", (String) a[2]);
                return null;
            }
            case "requestSendChannelTextMsg", "requestSendServerTextMsg" -> {
                sent.accept("channel", (String) a[1]);
                chat.accept("[b]You:[/b] " + a[1]);
                return null;
            }
            case "requestSendPrivateTextMsg" -> {
                sent.accept("private", (String) a[1]);
                chat.accept("[b]You to " + name((Integer) a[2]) + ":[/b] " + a[1]);
                return null;
            }
            case "requestClientPoke" -> {
                chat.accept("[i]You poke " + name((Integer) a[1]) + ": " + a[2] + "[/i]");
                return null;
            }
            case "printMessage" -> {
                chat.accept((String) a[1]);
                return null;
            }
            case "printMessageToCurrentTab" -> {
                chat.accept((String) a[0]);
                return null;
            }
            default -> { }
        }
        synchronized (this) {
            return switch (method.getName()) {
                case "getServerConnectionHandlerList" -> new long[] {SERVER};
                case "getCurrentServerConnectionHandlerID" -> SERVER;
                case "getConnectionStatus" -> ConnectStatus.CONNECTION_ESTABLISHED.value();
                case "getClientID" -> ME;
                case "getClientList" -> people.keySet().stream().mapToInt(Integer::intValue).toArray();
                case "getChannelList" -> channels.keySet().stream().mapToLong(Long::longValue).toArray();
                case "getChannelClientList" -> people.entrySet().stream().filter(e -> e.getValue().channel == (Long) a[1])
                        .mapToInt(Map.Entry::getKey).toArray();
                case "getChannelOfClient" -> people.containsKey((Integer) a[1]) ? people.get((Integer) a[1]).channel : 0L;
                case "getServerVariableAsString" -> (Integer) a[1] == VirtualServerProperties.UNIQUE_IDENTIFIER.value() ? "preview=" : "Preview server";
                case "getChannelVariableAsString" -> (Integer) a[2] == ChannelProperties.NAME.value() ? channels.getOrDefault((Long) a[1], "") : "";
                case "getChannelVariableAsUInt64" -> (Integer) a[2] == ChannelProperties.ORDER.value() ? (Long) a[1] - 1 : 0L;
                case "getClientVariableAsString" -> person((Integer) a[1], (Integer) a[2]);
                case "getClientSelfVariableAsString" -> person(ME, (Integer) a[1]);
                case "setClientSelfVariableAsString" -> {
                    if ((Integer) a[1] == ClientProperties.NICKNAME.value()) {
                        people.get(ME).name = (String) a[2];
                    }
                    yield null;
                }
                default -> nothing(method.getReturnType());
            };
        }
    }

    private String person(int client, int flag) {
        if (flag == ClientProperties.NICKNAME.value()) {
            return name(client);
        }
        return flag == ClientProperties.UNIQUE_IDENTIFIER.value() ? "preview-" + client + "=" : "";
    }

    private static Object nothing(Class<?> type) {
        if (type.isArray()) {
            return java.lang.reflect.Array.newInstance(type.getComponentType(), 0);
        }
        if (type == String.class) {
            return "";
        }
        if (!type.isPrimitive() || type == void.class) {
            return null;
        }
        return java.lang.reflect.Array.get(java.lang.reflect.Array.newInstance(type, 1), 0);
    }

    // ---- TeamSpeak ----------------------------------------------------------------------------

    @Override
    public void printToCurrentTab(String message) {
        chat.accept(message);
    }

    @Override
    public void printToTab(long connectionId, MessageTarget target, String message) {
        chat.accept(message);
    }

    @Override
    public long currentConnectionId() {
        return SERVER;
    }

    @Override
    public String clientLibVersion() {
        return "Preview";
    }

    @Override
    public Ts3Functions sdk() {
        return sdk;
    }
}
