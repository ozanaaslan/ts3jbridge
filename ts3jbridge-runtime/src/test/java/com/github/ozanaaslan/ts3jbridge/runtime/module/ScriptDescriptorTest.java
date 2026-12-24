package com.github.ozanaaslan.ts3jbridge.runtime.module;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.util.List;
import org.junit.jupiter.api.Test;

class ScriptDescriptorTest {

    @Test
    void everythingIsOptional() {
        ModuleDescriptorImpl d = ModuleDescriptorImpl.parseScript("My Dice.JS", "show('hi'); // @name no");
        assertEquals("my-dice", d.id());
        assertEquals("My Dice", d.name());
        assertEquals(ModuleDescriptorImpl.SCRIPT_MAIN, d.mainClass());
    }

    @Test
    void readsTheCommentAtTheTop() {
        ModuleDescriptorImpl d = ModuleDescriptorImpl.parseScript("a.js",
                "\uFEFF// @id dice\r\n// @name  Big Dice \r\n\r\n// some text\r\n// @version 2.1\r\n// @depends example, other\r\nlet x = 1;\r\n// @author no");
        assertEquals("dice", d.id());
        assertEquals("Big Dice", d.name());
        assertEquals("2.1", d.version());
        assertEquals(List.of("example", "other"), d.depends());
        assertEquals(List.of(), d.authors());
    }

    @Test
    void explainsAnUnusableFileName() {
        assertThrows(IllegalArgumentException.class, () -> ModuleDescriptorImpl.parseScript("\u00e4\u00f6.js", ""));
    }
}
