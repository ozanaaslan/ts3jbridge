package com.github.ozanaaslan.ts3jbridge.runtime.module;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.github.ozanaaslan.ts3jbridge.api.module.ModuleState;
import java.nio.file.Path;
import java.util.List;
import org.junit.jupiter.api.Test;

class ModuleOrderingTest {

    private static ModuleEntry entry(String id, List<String> depends, List<String> soft) {
        return new ModuleEntry(new ModuleDescriptorImpl(id, id, "1", "", List.of(), "x.Main", depends, soft), Path.of(id + ".jar"));
    }

    private static List<String> ids(List<ModuleEntry> entries) {
        return entries.stream().map(e -> e.descriptor.id()).toList();
    }

    @Test
    void dependenciesComeFirst() {
        var app = entry("app", List.of("lib"), List.of("extra"));
        var lib = entry("lib", List.of("core"), List.of());
        var core = entry("core", List.of(), List.of());
        var extra = entry("extra", List.of(), List.of("missing-soft-dep-is-fine"));
        assertEquals(List.of("core", "lib", "extra", "app"), ids(ModuleManager.order(List.of(app, lib, core, extra))));
    }

    @Test
    void missingDependencyFailsTransitively() {
        var a = entry("a", List.of("b"), List.of());
        var b = entry("b", List.of("gone"), List.of());
        var c = entry("c", List.of(), List.of());
        assertEquals(List.of("c"), ids(ModuleManager.order(List.of(a, b, c))));
        assertEquals(ModuleState.FAILED, a.state);
        assertTrue(b.failure.contains("gone"));
    }

    @Test
    void cyclesAreDetected() {
        var a = entry("a", List.of("b"), List.of());
        var b = entry("b", List.of("a"), List.of());
        var c = entry("c", List.of(), List.of());
        assertEquals(List.of("c"), ids(ModuleManager.order(List.of(a, b, c))));
        assertTrue(a.failure.startsWith("Dependency cycle"), a.failure);
    }

    @Test
    void descriptorValidation() {
        var d = ModuleDescriptorImpl.parse("{\"id\":\"hello\",\"main\":\"a.B\",\"author\":\"me\",\"depends\":[\"x\"]}");
        assertEquals("hello", d.name());
        assertEquals(List.of("me"), d.authors());
        assertEquals(List.of("x"), d.depends());
        org.junit.jupiter.api.Assertions.assertThrows(IllegalArgumentException.class,
                () -> ModuleDescriptorImpl.parse("{\"id\":\"Bad Id\",\"main\":\"a.B\"}"));
    }
}
