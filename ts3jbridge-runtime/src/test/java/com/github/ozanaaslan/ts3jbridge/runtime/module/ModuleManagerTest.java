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
import java.util.List;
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

    private void tool(boolean works, String... command) throws Exception {
        command[0] = Path.of(System.getProperty("java.home"), "bin", command[0]).toString();
        ProcessBuilder b = new ProcessBuilder(command).redirectErrorStream(true);
        b.environment().put("TS3JBRIDGE_KEY_PASSWORD", "testtest"); // of keys that only live as long as this test
        Process p = b.start();
        String text = new String(p.getInputStream().readAllBytes());
        assertEquals(works, p.waitFor() == 0, text);
    }

    /** As an author does it, in a folder that is served as the site of the author. */
    private void release(Path site, String version, String key, String more) throws Exception {
        tool(true, "java", Path.of("../tools/Release.java").toString(), jar(site.resolve("m.jar"), version, more).toString(), "--notes", "New <b>'things'</b>", "--key", folder.resolve(key).toString());
    }

    private static String refused(org.junit.jupiter.api.function.Executable what) {
        return assertThrows(IOException.class, what).getMessage();
    }

    @Test
    void updatesNeedTheKeyOfTheInstalledVersion() throws Exception {
        for (String key : new String[] {"nova", "eve"}) {
            tool(true, "keytool", "-genkeypair", "-alias", "author", "-keyalg", "EC", "-dname", "CN=" + key, "-storetype", "PKCS12", "-keystore", folder.resolve(key).toString(), "-storepass", "testtest");
        }
        Path site = Files.createDirectories(folder.resolve("site"));
        var server = com.sun.net.httpserver.HttpServer.create(new java.net.InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/", x -> {
            Path f = site.resolve(x.getRequestURI().getPath().substring(1));
            byte[] b = Files.exists(f) ? Files.readAllBytes(f) : new byte[1];
            x.sendResponseHeaders(Files.exists(f) ? 200 : 404, b.length);
            x.getResponseBody().write(b);
            x.close();
        });
        server.start();
        try {
            String more = ",\"updates\":\"http://127.0.0.1:" + server.getAddress().getPort() + "/m.json\"";
            ModuleManager manager = manager();
            ModuleUpdates updates = new ModuleUpdates(manager);
            release(site, "1.0", "nova", more);
            manager.install(site.resolve("m.jar"));
            assertTrue(ModuleUpdates.offered(manager.find("m").orElseThrow()));
            assertTrue(updates.check(manager.find("m").orElseThrow()).isEmpty());

            release(site, "1.10", "nova", more);
            ModuleUpdates.Update u = updates.check(manager.find("m").orElseThrow()).orElseThrow();
            assertEquals("1.10", u.to());
            assertEquals("New <b>'things'</b>", u.notes());
            updates.install(u);
            assertEquals("1.10", manager.find("m").orElseThrow().descriptor().version());
            assertEquals(ModuleState.ENABLED, state(manager));

            manager.disable("m");
            release(site, "1.11", "nova", more);
            updates.install(updates.check(manager.find("m").orElseThrow()).orElseThrow());
            assertEquals("1.11", manager.find("m").orElseThrow().descriptor().version());
            assertEquals(ModuleState.DISABLED, state(manager));
            manager.enable("m");

            release(site, "2", "eve", more); // somebody took over the site
            var stolen = updates.check(manager.find("m").orElseThrow()).orElseThrow();
            assertTrue(refused(() -> updates.install(stolen)).contains("not signed by the author"));
            assertTrue(refused(() -> manager.install(site.resolve("m.jar"))).contains("not signed by the author"));
            jar(site.resolve("m.jar"), "2", more);
            assertTrue(refused(() -> updates.install(stolen)).contains("not the one that was announced"));
            assertTrue(refused(() -> manager.install(site.resolve("m.jar"))).contains("not signed by the author"));
            release(site, "1.0", "nova", more); // an old one with a new number in the description
            Files.writeString(site.resolve("m.json"), Files.readString(site.resolve("m.json")).replace("\"1.0\"", "\"9\""));
            var old = updates.check(manager.find("m").orElseThrow()).orElseThrow();
            assertTrue(refused(() -> updates.install(old)).contains("not version 9"));
            assertEquals("1.11", manager.find("m").orElseThrow().descriptor().version());
            assertEquals(ModuleState.ENABLED, state(manager));

            manager.remove("m"); // the user decides so
            release(site, "2", "eve", more);
            manager.install(site.resolve("m.jar"));
            assertEquals("2", manager.find("m").orElseThrow().descriptor().version());
            manager.disableAll();

        } finally {
            server.stop(0);
        }
    }

    @Test
    void updatesFromRepositories() throws Exception {
        assertEquals(List.of(java.net.URI.create("https://github.com/me/mine/releases/latest/download/m.json")), ModuleUpdates.places("me/mine", "m"));
        assertEquals(ModuleUpdates.places("me/mine", "m"), ModuleUpdates.places("https://github.com/me/mine.git", "m"));
        assertEquals(List.of(java.net.URI.create("https://a.example/x/m.json")), ModuleUpdates.places("https://a.example/x/m.json", "m"));
        assertTrue(ModuleUpdates.places("https://codeberg.org/me/mine/", "m").contains(java.net.URI.create("https://codeberg.org/me/mine/releases/download/latest/m.json")));
        assertTrue(ModuleUpdates.places("https://gitlab.com/group/sub/mine", "m").contains(java.net.URI.create("https://gitlab.com/group/sub/mine/-/releases/permalink/latest/downloads/m.json")));
        for (String wrong : new String[] {"mine", "a b/c", "../x/y", "https:///x"}) {
            assertThrows(IOException.class, () -> ModuleUpdates.places(wrong, "m"), wrong);
        }

        tool(true, "keytool", "-genkeypair", "-alias", "author", "-keyalg", "EC", "-dname", "CN=nova", "-storetype", "PKCS12", "-keystore", folder.resolve("nova").toString(), "-storepass", "testtest");
        Path site = Files.createDirectories(folder.resolve("site"));
        for (String newest : new String[] {"/me/mine/releases/download/latest/", "/me/mine/-/releases/permalink/latest/downloads/", "/me/mine/releases/latest/download/"}) {
            var server = com.sun.net.httpserver.HttpServer.create(new java.net.InetSocketAddress("127.0.0.1", 0), 0);
            server.createContext("/", x -> { // everything else is a page for people, as at GitLab without a login
                String path = x.getRequestURI().getPath();
                byte[] b = path.startsWith(newest) ? Files.readAllBytes(site.resolve(path.substring(newest.length()))) : "<html>Sign in</html>".getBytes();
                x.sendResponseHeaders(200, b.length);
                x.getResponseBody().write(b);
                x.close();
            });
            server.start();
            try {
                String more = ",\"updates\":\"http://127.0.0.1:" + server.getAddress().getPort() + "/me/mine\"";
                ModuleManager manager = manager();
                ModuleUpdates updates = new ModuleUpdates(manager);
                release(site, "1.0", "nova", more);
                manager.install(site.resolve("m.jar"));
                assertTrue(updates.check(manager.find("m").orElseThrow()).isEmpty());
                release(site, "1.1", "nova", more);
                updates.install(updates.check(manager.find("m").orElseThrow()).orElseThrow());
                assertEquals("1.1", manager.find("m").orElseThrow().descriptor().version());
                manager.remove("m");
                manager.disableAll();
            } finally {
                server.stop(0);
            }
        }
    }

    @Test
    void newVersionOfThePluginItself() throws Exception {
        var server = com.sun.net.httpserver.HttpServer.create(new java.net.InetSocketAddress("127.0.0.1", 0), 0);
        String[] to = {"/x/releases/tag/v0.2.0"};
        server.createContext("/", x -> {
            x.getResponseHeaders().add("Location", to[0]);
            x.sendResponseHeaders(to[0].isEmpty() ? 404 : 302, -1);
            x.close();
        });
        server.start();
        try {
            var at = java.net.URI.create("http://127.0.0.1:" + server.getAddress().getPort() + "/x/releases/latest");
            assertEquals("0.2.0", ModuleUpdates.plugin("0.1.0", at).orElseThrow());
            assertEquals("0.2.0", ModuleUpdates.plugin("0.2.0-SNAPSHOT", at).orElseThrow());
            assertTrue(ModuleUpdates.plugin("0.2.0", at).isEmpty());
            to[0] = "/x/releases"; // none yet
            assertTrue(ModuleUpdates.plugin("0.1.0", at).isEmpty());
            to[0] = "";
            assertTrue(refused(() -> ModuleUpdates.plugin("0.1.0", at)).contains("404"));
        } finally {
            server.stop(0);
        }
    }

    @Test
    void whatIsNotSignedGetsNoUpdates() throws Exception {
        ModuleManager manager = manager();
        manager.install(jar(folder.resolve("m.jar"), "1", ",\"updates\":\"https://example.invalid/m.json\""));
        assertTrue(refused(() -> new ModuleUpdates(manager).check(manager.find("m").orElseThrow())).contains("not signed"));
        manager.disableAll();
    }

    @Test
    void versionsAreCompared() {
        assertTrue(ModuleUpdates.compare("1.10", "1.9") > 0);
        assertEquals(0, ModuleUpdates.compare("1.0", "1"));
        assertTrue(ModuleUpdates.compare("0.1.0-SNAPSHOT", "0.1.0") < 0);
        assertTrue(ModuleUpdates.compare("0.1.0", "0.1.0-SNAPSHOT") > 0);
        assertTrue(ModuleUpdates.compare("2-beta", "1.9") > 0);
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
