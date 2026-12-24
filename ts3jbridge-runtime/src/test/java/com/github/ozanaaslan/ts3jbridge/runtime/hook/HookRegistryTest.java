package com.github.ozanaaslan.ts3jbridge.runtime.hook;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.github.ozanaaslan.ts3jbridge.api.TeamSpeak;
import com.github.ozanaaslan.ts3jbridge.api.client.Servers;
import com.github.ozanaaslan.ts3jbridge.api.event.sdk.HotkeyEvent;
import com.github.ozanaaslan.ts3jbridge.api.event.sdk.MenuItemEvent;
import com.github.ozanaaslan.ts3jbridge.api.hook.Hooks;
import com.github.ozanaaslan.ts3jbridge.api.log.Logger;
import com.github.ozanaaslan.ts3jbridge.api.sdk.Ts3Functions;
import com.github.ozanaaslan.ts3jbridge.runtime.event.EventBusImpl;
import com.github.ozanaaslan.ts3jbridge.runtime.log.RuntimeLog;
import java.lang.reflect.Proxy;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;

class HookRegistryTest {

    private final List<String> calls = new ArrayList<>();
    private final Logger logger = RuntimeLog.inMemoryForTests().logger("t");
    private final EventBusImpl bus = new EventBusImpl();
    private final HookRegistry registry = new HookRegistry(fakeTeamSpeak(), bus.view("ts3jbridge", logger));
    private final Hooks hooks = registry.forOwner("mod", logger);

    private TeamSpeak fakeTeamSpeak() {
        Ts3Functions sdk = (Ts3Functions) Proxy.newProxyInstance(Ts3Functions.class.getClassLoader(), new Class<?>[] {Ts3Functions.class}, (p, m, a) -> {
            calls.add(m.getName() + " " + List.of(a));
            return null;
        });
        return (TeamSpeak) Proxy.newProxyInstance(TeamSpeak.class.getClassLoader(), new Class<?>[] {TeamSpeak.class},
                (p, m, a) -> m.getName().equals("servers") ? Servers.of(sdk) : sdk);
    }

    @Test
    void menuEntriesReachTheirHandlerAndFollowTheModule() {
        hooks.clientMenu("Greet", c -> calls.add("client " + c.id() + "@" + c.server().id()));
        hooks.channelMenu("Look", c -> calls.add("channel " + c.id()));
        assertEquals("2\t1000\tGreet\n1\t1001\tLook\n", registry.readMenus("plugin"));

        bus.post(new MenuItemEvent(5, 2, 1000, 9));
        bus.post(new MenuItemEvent(5, 1, 1001, 42));
        bus.post(new MenuItemEvent(5, 0, 1, 0)); // the runtime's own entry
        assertEquals(List.of("client 9@5", "channel 42"), calls);

        calls.clear();
        registry.removeOwner("mod");
        assertEquals(List.of("setPluginMenuEnabled [plugin, 1000, 0]", "setPluginMenuEnabled [plugin, 1001, 0]"), calls);
        bus.post(new MenuItemEvent(5, 2, 1000, 9));
        assertEquals(2, calls.size());

        calls.clear();
        hooks.clientMenu("Greet", c -> calls.add("again")); // module enabled again: same entry
        bus.post(new MenuItemEvent(5, 2, 1000, 9));
        assertEquals(List.of("setPluginMenuEnabled [plugin, 1000, 1]", "again"), calls);
    }

    @Test
    void hotkeysUseAStableKeyword() {
        var sub = hooks.hotkey("hello", "Say\thello", () -> calls.add("hello"));
        assertEquals("mod.hello\tSay hello\n", registry.readHotkeys());
        bus.post(new HotkeyEvent("mod.hello"));
        bus.post(new HotkeyEvent("other"));
        assertThrows(IllegalStateException.class, () -> hooks.hotkey("hello", "x", () -> {}));
        assertThrows(IllegalArgumentException.class, () -> hooks.hotkey("a b", "x", () -> {}));
        sub.unsubscribe();
        bus.post(new HotkeyEvent("mod.hello"));
        assertEquals(List.of("hello"), calls);
    }

    @Test
    void infoTextsAreJoinedAndOneFailureDoesNotHideTheOthers() {
        hooks.clientInfo(c -> "ID " + c.id());
        hooks.clientInfo(c -> {
            throw new IllegalStateException("broken");
        });
        hooks.clientInfo(c -> null);
        hooks.clientInfo(c -> "second");
        assertEquals("ID 9\nsecond", registry.infoText(5, 9, 2));
        assertNull(registry.infoText(5, 9, 1));
        registry.removeOwner("mod");
        assertNull(registry.infoText(5, 9, 2));
    }

    @Test
    void longTextsAreCutBetweenCharacters() {
        String cut = HookRegistry.clean("\uD83C\uDFA7".repeat(60));
        assertTrue(cut.getBytes(StandardCharsets.UTF_8).length <= 127);
        assertEquals("\uD83C\uDFA7".repeat(31), cut);
    }
}
