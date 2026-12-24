package com.github.ozanaaslan.ts3jbridge.runtime.module;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.github.ozanaaslan.ts3jbridge.api.log.Logger;
import com.github.ozanaaslan.ts3jbridge.api.module.Module;
import com.github.ozanaaslan.ts3jbridge.api.module.ModuleState;
import com.github.ozanaaslan.ts3jbridge.runtime.event.EventBusImpl;
import com.github.ozanaaslan.ts3jbridge.runtime.log.RuntimeLog;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.jar.JarOutputStream;
import java.util.zip.ZipEntry;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** Installing, replacing and removing real jars. */
class ModuleManagerTest {

    /** Reads a file of its own jar by URL, as loading an icon does. */
    public static final class ReadsItsJar extends Module {
        @Override
        public void onEnable() throws Exception {
            try (InputStream in = getClass().getClassLoader().getResource("module.json").openStream()) {
                in.readAllBytes();
            }
        }
    }

    @TempDir
    Path folder;
    private Path modules;

    @BeforeEach
    void folders() throws IOException {
        modules = Files.createDirectories(folder.resolve("modules"));
    }

    private ModuleManager manager() {
        return new ModuleManager(modules, folder.resolve("config"), RuntimeLog.inMemoryForTests(), new EventBusImpl(), null, new ModuleManager.UiHooks() {
            @Override
            public com.github.ozanaaslan.ts3jbridge.api.ui.Ui forModule(String id, Logger logger) {
                return null;
            }

            @Override
            public com.github.ozanaaslan.ts3jbridge.api.hook.Hooks hooks(String id, Logger logger) {
                return null;
            }

            @Override
            public com.github.ozanaaslan.ts3jbridge.api.audio.Audio audio(String id, com.github.ozanaaslan.ts3jbridge.api.event.EventBus events, Logger logger) {
                return null;
            }

            @Override
            public com.github.ozanaaslan.ts3jbridge.api.widget.Widgets widgets(String id, Logger logger) {
                return null;
            }

            @Override
            public void removeOwner(String id) {}

            @Override
            public ClassLoader qtLoader() {
                return null;
            }
        });
    }

    private static Path jar(Path file, String version, String more) throws IOException {
        String type = ReadsItsJar.class.getName();
        String path = type.replace('.', '/') + ".class";
        try (OutputStream out = Files.newOutputStream(file); JarOutputStream jar = new JarOutputStream(out);
             InputStream in = ReadsItsJar.class.getClassLoader().getResourceAsStream(path)) {
            jar.putNextEntry(new ZipEntry("module.json"));
            jar.write(("{\"id\":\"m\",\"version\":\"" + version + "\",\"main\":\"" + type + "\"" + more + "}").getBytes(StandardCharsets.UTF_8));
            jar.putNextEntry(new ZipEntry(path));
            in.transferTo(jar);
        }
        return file;
    }

    private static ModuleState state(ModuleManager manager) {
        return manager.find("m").orElseThrow().state();
    }

    @Test
    void aModuleThatReadItsJarCanBeReplacedAndRemoved() throws Exception {
        ModuleManager manager = manager();
        manager.install(jar(folder.resolve("m.jar"), "1", ""));
        assertEquals(ModuleState.ENABLED, state(manager), () -> manager.find("m").orElseThrow().failure().toString());
        manager.install(jar(folder.resolve("m.jar"), "2", ""));
        assertEquals(ModuleState.ENABLED, state(manager));
        assertEquals("2", manager.find("m").orElseThrow().descriptor().version());
        manager.remove("m");
        try (var left = Files.list(modules)) {
            assertEquals(0, left.count());
        }
    }

    @Test
    void theOldVersionGoesOnIfReplacingFails() throws Exception {
        ModuleManager manager = manager();
        manager.install(jar(folder.resolve("m.jar"), "1", ""));
        Path next = jar(folder.resolve("m.jar"), "2", "");
        Files.createDirectories(modules.resolve("m.jar.new/in-the-way")); // the copy cannot be written
        assertThrows(IOException.class, () -> manager.install(next));
        assertEquals(ModuleState.ENABLED, state(manager));
        assertEquals("1", manager.find("m").orElseThrow().descriptor().version());
        manager.disableAll();
    }

    @Test
    void modulesWithoutAutostartWaitForTheUser() throws Exception {
        jar(modules.resolve("m.jar"), "1", ",\"autostart\":false");
        ModuleManager first = manager();
        first.loadAndEnableAll();
        assertEquals(ModuleState.DISABLED, state(first));
        assertTrue(first.isDisabled("m"));
        first.enable("m");
        assertEquals(ModuleState.ENABLED, state(first));
        first.disableAll();

        ModuleManager second = manager(); // remembered
        second.loadAndEnableAll();
        assertEquals(ModuleState.ENABLED, state(second));
        assertFalse(second.isDisabled("m"));
        second.disable("m");

        ModuleManager third = manager();
        third.loadAndEnableAll();
        assertEquals(ModuleState.DISABLED, state(third));
    }

    @Test
    void autostartInScripts() {
        assertTrue(ModuleDescriptorImpl.parseScript("a.js", "// @name A\nlog(1)").autostart());
        assertFalse(ModuleDescriptorImpl.parseScript("a.js", "// @name A\n// @autostart   false\nlog(1)").autostart());
    }
}
