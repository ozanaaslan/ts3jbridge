package com.github.ozanaaslan.ts3jbridge.runtime.module;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;

import com.github.ozanaaslan.ts3jbridge.runtime.log.RuntimeLog;
import com.github.ozanaaslan.ts3jbridge.runtime.module.ModuleTrust.Signature;
import java.nio.file.FileSystems;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.jar.JarEntry;
import java.util.jar.JarOutputStream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class ModuleTrustTest {

    @TempDir
    Path dir;

    private ModuleTrust trust() {
        return new ModuleTrust(dir.resolve("files.properties"), RuntimeLog.inMemoryForTests().logger("t"));
    }

    private Path jar(String name, String text) throws Exception {
        Path p = dir.resolve(name);
        try (JarOutputStream out = new JarOutputStream(Files.newOutputStream(p))) {
            for (String e : new String[] {"module.json", "a/B.class"}) {
                out.putNextEntry(new JarEntry(e));
                out.write((e + text).getBytes());
                out.closeEntry();
            }
        }
        return p;
    }

    private void tool(String... command) throws Exception {
        command[0] = Path.of(System.getProperty("java.home"), "bin", command[0]).toString();
        Process p = new ProcessBuilder(command).redirectErrorStream(true).start();
        String text = new String(p.getInputStream().readAllBytes());
        assertEquals(0, p.waitFor(), text);
    }

    /** A key only for this test. */
    private void key(String alias) throws Exception {
        tool("keytool", "-genkeypair", "-alias", alias, "-keyalg", "EC", "-dname", "CN=" + alias, "-keystore", dir.resolve("keys").toString(), "-storepass", "testtest");
    }

    private void sign(Path jar, String alias) throws Exception {
        tool("jarsigner", "-keystore", dir.resolve("keys").toString(), "-storepass", "testtest", jar.toString(), alias);
    }

    @Test
    void anotherFileIsNoticed() throws Exception {
        var first = trust().look("m", jar("m.jar", "1")).orElseThrow();
        assertEquals(Signature.NONE, first.signature());
        assertEquals("", first.changed());
        assertEquals("", trust().look("m", dir.resolve("m.jar")).orElseThrow().changed());
        var second = trust().look("m", jar("m.jar", "22")).orElseThrow();
        assertNotEquals(first.sha256(), second.sha256());
        assertEquals(java.time.LocalDate.now().toString(), second.changed());
    }

    @Test
    void theKeyIsRemembered() throws Exception {
        key("nova");
        key("eve");
        Path m = jar("m.jar", "1");
        sign(m, "nova");
        var r = trust().look("m", m).orElseThrow();
        assertEquals(Signature.SIGNED, r.signature());
        assertEquals("CN=nova", r.signer());
        sign(jar("m.jar", "update"), "nova");
        assertEquals(Signature.SIGNED, trust().look("m", m).orElseThrow().signature());
        sign(jar("m.jar", "stolen"), "eve");
        assertEquals(Signature.OTHER_KEY, trust().look("m", m).orElseThrow().signature());
        jar("m.jar", "unsigned");
        assertEquals(Signature.OTHER_KEY, trust().look("m", m).orElseThrow().signature());
        ModuleTrust t = trust();
        t.forget("m");
        assertEquals(Signature.NONE, t.look("m", m).orElseThrow().signature());
    }

    @Test
    void whatWasChangedOrAddedAfterwardsIsBroken() throws Exception {
        key("nova");
        for (String entry : new String[] {"a/B.class", "a/New.class"}) {
            Path m = jar(entry.length() + ".jar", "1");
            sign(m, "nova");
            try (var zip = FileSystems.newFileSystem(m)) {
                Files.writeString(zip.getPath(entry), "other");
            }
            assertEquals(Signature.BROKEN, trust().look(entry, m).orElseThrow().signature());
        }
    }
}
