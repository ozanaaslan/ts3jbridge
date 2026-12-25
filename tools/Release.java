import java.io.Console;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.zip.ZipFile;

/**
 * Signs a module and writes the description that the Module Manager looks for updates in. For authors of modules:
 * <pre>
 *   java tools/Release.java my-module.jar
 *   java tools/Release.java windows=win/my-module.jar linux=linux/my-module.jar --notes "Less noise"
 * </pre>
 * Then upload the jars and the .json next to each other. With several files, add the system to their names first.
 * The first time it makes a key in your home folder. Keep that file and its password: without them nobody accepts updates
 * of you any more, and whoever has them can publish in your name.
 */
class Release {

    public static void main(String[] args) throws Exception {
        Map<String, Path> files = new LinkedHashMap<>();
        String notes = "";
        Path keys = Path.of(System.getProperty("user.home"), ".ts3jbridge", "author.p12");
        for (int i = 0; i < args.length; i++) {
            Matcher m = Pattern.compile("(?:(windows|linux|mac|any)=)?(.+\\.jar)").matcher(args[i]);
            if (args[i].equals("--notes") && i + 1 < args.length) {
                notes = args[++i];
            } else if (args[i].equals("--key") && i + 1 < args.length) {
                keys = Path.of(args[++i]);
            } else if (m.matches()) {
                files.put(m.group(1) == null ? "any" : m.group(1), Path.of(m.group(2)));
            } else {
                files.clear();
                break;
            }
        }
        if (files.isEmpty()) {
            System.err.println("java tools/Release.java [windows=|linux=|mac=]module.jar ... [--notes \"What is new\"] [--key file.p12]");
            System.exit(2);
        }
        Console console = System.console();
        String password = System.getenv("TS3JBRIDGE_KEY_PASSWORD"); // for builds without a person
        if (password == null && console != null) {
            password = new String(console.readPassword("Password of your key%s: ", Files.exists(keys) ? "" : " (a new one, at least 6 characters)"));
        }
        if (password == null || password.length() < 6) {
            System.err.println("No password, or it is too short");
            System.exit(2);
        }
        if (!Files.exists(keys)) {
            if (console == null) {
                System.err.println("There is no key in " + keys);
                System.exit(2);
            }
            String name = console.readLine("Your name as everybody will see it: ").replaceAll("[,+=\"\\\\<>;#]", " ").strip();
            Files.createDirectories(keys.toAbsolutePath().getParent());
            run(password, "keytool", "-genkeypair", "-alias", "author", "-keyalg", "EC", "-groupname", "secp256r1", "-validity", "36500", "-dname", "CN=" + name,
                    "-storetype", "PKCS12", "-keystore", keys.toString(), "-storepass:env", "RELEASE_PASSWORD");
            System.out.println("Your new key: " + keys + ". Make a copy of it.");
        }
        String id = null;
        String version = null;
        List<String> entries = new ArrayList<>();
        for (Map.Entry<String, Path> f : files.entrySet()) {
            Path jar = f.getValue();
            String json;
            try (ZipFile z = new ZipFile(jar.toFile())) {
                json = new String(z.getInputStream(z.getEntry("module.json")).readAllBytes(), StandardCharsets.UTF_8);
            }
            String i = value(json, "id");
            String v = value(json, "version");
            if (id != null && !(id.equals(i) && version.equals(v))) {
                throw new IOException("The files are not the same module in the same version");
            }
            id = i;
            version = v;
            if (!json.contains("\"updates\"")) {
                System.out.println("Note: module.json in " + jar.getFileName() + " has no \"updates\", so nobody will look for this file");
            }
            run(password, "jarsigner", "-keystore", keys.toString(), "-storepass:env", "RELEASE_PASSWORD", jar.toString(), "author");
            String sum = HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(Files.readAllBytes(jar)));
            entries.add("    \"" + f.getKey() + "\": {\"url\": " + quoted(jar.getFileName().toString()) + ", \"sha256\": \"" + sum + "\"}");
        }
        if (files.values().stream().map(Path::getFileName).distinct().count() < files.size()) {
            throw new IOException("Files for different systems need different names");
        }
        Path to = files.values().iterator().next().resolveSibling(id + ".json");
        Files.writeString(to, "{\n  \"id\": " + quoted(id) + ",\n  \"version\": " + quoted(version) + ",\n  \"notes\": " + quoted(notes) + ",\n  \"files\": {\n"
                + String.join(",\n", entries) + "\n  }\n}\n");
        System.out.println("Signed. Upload " + files.values() + " and " + to);
    }

    private static String value(String json, String key) throws IOException {
        Matcher m = Pattern.compile("\"" + key + "\"\\s*:\\s*\"([^\"\\\\]+)\"").matcher(json);
        if (!m.find()) {
            throw new IOException("module.json has no \"" + key + "\"");
        }
        return m.group(1);
    }

    private static String quoted(String s) {
        return "\"" + s.replace("\\", "\\\\").replace("\"", "\\\"").replace("\n", "\\n").replace("\r", "").replace("\t", " ") + "\"";
    }

    private static void run(String password, String... command) throws Exception {
        command[0] = Path.of(System.getProperty("java.home"), "bin", command[0]).toString();
        ProcessBuilder b = new ProcessBuilder(command).redirectErrorStream(true);
        b.environment().put("RELEASE_PASSWORD", password);
        Process p = b.start();
        String text = new String(p.getInputStream().readAllBytes());
        if (p.waitFor() != 0) {
            throw new IOException(text.strip());
        }
    }
}
