package com.github.ozanaaslan.ts3jbridge.qt;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import java.util.regex.MatchResult;
import org.junit.jupiter.api.Test;

class ChatLinksTest {

    private static List<String> found(String text) {
        return ChatLinks.link("shadow").matcher(text).results().map(MatchResult::group).toList();
    }

    @Test
    void findsLinks() {
        assertEquals(List.of("shadow://voice.example.com:9797", "Shadow://callme"), found("Come to shadow://voice.example.com:9797, or (Shadow://callme)."));
        assertEquals(List.of(), found("https://example.com foreshadow://x shadow:// "));
    }

    @Test
    void knowsWhoWrote() {
        assertEquals("ab+/c1=", ChatLinks.person("client://5/ab+/c1=~Mia%20B"));
        assertEquals("ab+/c1=", ChatLinks.person("client://5/ab%2B/c1%3D~Mia"));
        assertEquals("", ChatLinks.person("shadow://client://5/a~b"));
        assertEquals("", ChatLinks.person("https://example.com"));
        assertTrue(ChatLinks.begins("<21:14:03> "));
        assertTrue(ChatLinks.begins("[9:14 PM] "));
        assertTrue(ChatLinks.begins(""));
        assertFalse(ChatLinks.begins("<21:14:03> Ask "));
        assertFalse(ChatLinks.begins("<hey you> "));
    }
}
