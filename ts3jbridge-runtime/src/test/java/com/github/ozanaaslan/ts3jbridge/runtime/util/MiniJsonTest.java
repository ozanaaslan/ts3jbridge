package com.github.ozanaaslan.ts3jbridge.runtime.util;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

class MiniJsonTest {

    @Test
    void parsesNestedValues() {
        Object v = MiniJson.parse("{\"a\": [1, 2.5, true, null, \"x\\u00e9\\n\"], \"b\": {}}");
        Map<?, ?> m = (Map<?, ?>) v;
        assertEquals(List.of(1L, 2.5, true), ((List<?>) m.get("a")).subList(0, 3));
        assertEquals("x\u00e9\n", ((List<?>) m.get("a")).get(4));
        assertEquals(Map.of(), m.get("b"));
    }

    @Test
    void reportsPosition() {
        var e = assertThrows(IllegalArgumentException.class, () -> MiniJson.parse("{\n  \"a\": }"));
        assertEquals(true, e.getMessage().contains("line 2"), e.getMessage());
    }

    @Test
    void rejectsTrailingContent() {
        assertThrows(IllegalArgumentException.class, () -> MiniJson.parse("{} x"));
    }
}
