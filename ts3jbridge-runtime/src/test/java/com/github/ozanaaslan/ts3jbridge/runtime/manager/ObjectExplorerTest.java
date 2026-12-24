package com.github.ozanaaslan.ts3jbridge.runtime.manager;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import org.junit.jupiter.api.Test;

class ObjectExplorerTest {

    @Test
    void parsesTypedArguments() {
        assertArrayEquals(new Object[] {42, 5_000_000_000L, 3.5, true, "a, b", "plain", null},
                ObjectExplorer.parseArgs("42, 5000000000, 3.5, true, \"a, b\", plain, null"));
    }

    @Test
    void emptyMeansNoArguments() {
        assertEquals(0, ObjectExplorer.parseArgs("  ").length);
    }

    @Test
    void rejectsUnclosedQuote() {
        assertThrows(IllegalArgumentException.class, () -> ObjectExplorer.parseArgs("\"oops"));
    }
}
