package com.github.ozanaaslan.ts3jbridge.runtime.widget;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.github.ozanaaslan.ts3jbridge.api.TeamSpeak;
import com.github.ozanaaslan.ts3jbridge.api.client.Servers;
import com.github.ozanaaslan.ts3jbridge.api.log.Logger;
import com.github.ozanaaslan.ts3jbridge.api.sdk.Ts3Functions;
import com.github.ozanaaslan.ts3jbridge.api.widget.Element;
import com.github.ozanaaslan.ts3jbridge.runtime.event.EventBusImpl;
import com.github.ozanaaslan.ts3jbridge.runtime.log.RuntimeLog;
import com.github.ozanaaslan.ts3jbridge.runtime.widget.Grid.Cell;
import java.lang.reflect.Proxy;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.BooleanSupplier;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class WidgetsTest {

    @TempDir
    Path dir;

    private final Logger logger = RuntimeLog.inMemoryForTests().logger("t");

    private WidgetRegistry registry() {
        Ts3Functions sdk = (Ts3Functions) Proxy.newProxyInstance(Ts3Functions.class.getClassLoader(), new Class<?>[] {Ts3Functions.class},
                (p, m, a) -> m.getReturnType() == long.class ? (Object) 0L : m.getReturnType() == int.class ? (Object) 0 : null);
        TeamSpeak ts = (TeamSpeak) Proxy.newProxyInstance(TeamSpeak.class.getClassLoader(), new Class<?>[] {TeamSpeak.class},
                (p, m, a) -> m.getName().equals("servers") ? Servers.of(sdk) : sdk);
        return new WidgetRegistry(ts, new EventBusImpl().view("ts3jbridge", logger), dir.resolve("widgets.properties"), logger);
    }

    private static void await(BooleanSupplier done) throws InterruptedException {
        for (int i = 0; i < 300 && !done.getAsBoolean(); i++) {
            Thread.sleep(10);
        }
        assertTrue(done.getAsBoolean());
    }

    @Test
    void widgetsFallUpAndNeverOverlap() {
        Map<String, Cell> cells = new LinkedHashMap<>();
        cells.put("wide", new Cell(0, 50, 6, 4));
        cells.put("left", new Cell(0, 0, 3, 10));
        cells.put("right", new Cell(3, 7, 3, 2));
        Map<String, Cell> out = Grid.arrange(cells);
        assertEquals(new Cell(0, 0, 3, 10), out.get("left"));
        assertEquals(new Cell(3, 0, 3, 2), out.get("right"));
        assertEquals(new Cell(0, 10, 6, 4), out.get("wide"));
        assertEquals(14, Grid.rows(out));
    }

    @Test
    void draggingSwapsPastTheMiddle() {
        Map<String, Cell> cells = Grid.arrange(Map.of("a", new Cell(0, 0, 6, 10), "b", new Cell(0, 10, 6, 10)));
        assertEquals(10, Grid.drag(cells, "b", new Cell(0, 6, 6, 10)).get("b").row());
        assertEquals(0, Grid.drag(cells, "b", new Cell(0, 4, 6, 10)).get("b").row());
        assertEquals(10, Grid.drag(cells, "b", new Cell(0, 4, 6, 10)).get("a").row());
        assertEquals(10, Grid.drag(cells, "a", new Cell(0, 16, 6, 10)).get("a").row());
        assertEquals(new Cell(3, 0, 3, 1), new Cell(9, -2, 3, 1)); // kept inside
    }

    @Test
    void handlersRunThenTheWidgetIsDrawnAgain() throws Exception {
        WidgetRegistry registry = registry();
        AtomicInteger n = new AtomicInteger();
        registry.forOwner("mod", logger).add("count", "Count", server -> Element.button("n=" + n, n::incrementAndGet));
        WidgetRegistry.Slot slot = registry.all().get(0);
        await(() -> slot.shown() instanceof Element.Button b && b.text().equals("n=0"));
        slot.perform(((Element.Button) slot.shown()).onClick());
        await(() -> slot.shown() instanceof Element.Button b && b.text().equals("n=1"));
        registry.removeOwner("mod");
        assertTrue(registry.all().isEmpty());
    }

    @Test
    void aBrokenWidgetShowsItsErrorAndRecovers() throws Exception {
        WidgetRegistry registry = registry();
        boolean[] broken = {true};
        var widget = registry.forOwner("mod", logger).add("w", "W", server -> {
            if (broken[0]) {
                throw new IllegalStateException("no luck");
            }
            return Element.text("fine");
        });
        WidgetRegistry.Slot slot = registry.all().get(0);
        await(() -> slot.shown() instanceof Element.Text t && t.text().equals("Error: no luck"));
        broken[0] = false;
        widget.update();
        await(() -> slot.shown() instanceof Element.Text t && t.text().equals("fine"));
    }

    @Test
    void placementSurvivesARestart() {
        WidgetRegistry first = registry();
        first.forOwner("mod", logger).add("a", "A", s -> Element.line());
        first.forOwner("mod", logger).add("b", "B", s -> Element.line());
        first.place(Map.of("mod/a", new Cell(3, 8, 3, 5)));
        first.setHidden(first.all().get(1), true);
        first.setAbove(true);

        WidgetRegistry second = registry();
        second.forOwner("mod", logger).add("b", "B", s -> Element.line());
        second.forOwner("mod", logger).add("a", "A", s -> Element.line());
        assertTrue(second.isAbove());
        assertEquals(1, second.visible().size());
        assertEquals(new Cell(3, 8, 3, 5), second.visible().values().iterator().next());
        second.resetPlacement();
        assertEquals(2, second.visible().size());
    }
}
