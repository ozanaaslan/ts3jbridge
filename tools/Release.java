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
import javax.swing.JOptionPane;
import javax.swing.JPasswordField;
import javax.swing.JTextField;
import javax.swing.SwingUtilities;

/**
 * Signs a module and writes the description that the Module Manager looks for updates in. For authors of modules:
 * <pre>
 *   java tools/Release.java my-module.jar
 *   java tools/Release.java windows=win/my-module.jar linux=linux/my-module.jar --notes "Less noise"
 * </pre>
 * Without a console, as inside IntelliJ, it asks in a small window. {@code --new-key} only makes the key.
 * Then upload the jars and the .json next to each other. With several files, add the system to their names first.
 * The first time it makes a key in your home folder. Keep that file and its password: without them nobody accepts updates
 * of you any more, and whoever has them can publish in your name.
 */
class Release {

    public static void main(String[] args) throws Exception {
        Map<String, Path> files = new LinkedHashMap<>();
        String notes = "";
        boolean onlyKey = false;
        Path keys = Path.of(System.getProperty("user.home"), ".ts3jbridge", "author.p12");
        for (int i = 0; i < args.length; i++) {
            Matcher m = Pattern.compile("(?:(windows|linux|mac|any)=)?(.+\\.jar)").matcher(args[i]);
            if (args[i].equals("--notes") && i + 1 < args.length) {
                notes = args[++i];
            } else if (args[i].equals("--key") && i + 1 < args.length) {
                keys = Path.of(args[++i]);
            } else if (args[i].equals("--new-key")) {
                onlyKey = true;
            } else if (m.matches()) {
                files.put(m.group(1) == null ? "any" : m.group(1), Path.of(m.group(2)));
            } else {
                files.clear();
                break;
            }
        }
        if (files.isEmpty() && !onlyKey) {
            System.err.println("java tools/Release.java [windows=|linux=|mac=]module.jar ... [--notes \"What is new\"] [--key file.p12]");
            System.exit(2);
        }
        if (onlyKey && Files.exists(keys)) {
            System.out.println("You already have a key: " + keys);
            return;
        }
        boolean fresh = !Files.exists(keys);
        String password = System.getenv("TS3JBRIDGE_KEY_PASSWORD"); // for builds without a person
        String name = "";
        if (password == null) {
            if (fresh) {
                name = ask("Your name as everybody will see it", false).replaceAll("[,+=\"\\\\<>;#]", " ").strip();
            }
            password = ask(fresh ? "A new password for your key, at least 6 characters" : "Password of your key", true);
            if (fresh && !password.equals(ask("The same password again", true))) {
                System.err.println("The passwords are not the same");
                System.exit(2);
            }
        } else if (fresh) {
            System.err.println("There is no key in " + keys);
            System.exit(2);
        }
        if (password.length() < 6 || fresh && name.isEmpty()) {
            System.err.println("No name, or the password is too short");
            System.exit(2);
        }
        if (fresh) {
            Files.createDirectories(keys.toAbsolutePath().getParent());
            run(password, "keytool", "-genkeypair", "-alias", "author", "-keyalg", "EC", "-groupname", "secp256r1", "-validity", "36500", "-dname", "CN=" + name,
                    "-storetype", "PKCS12", "-keystore", keys.toString(), "-storepass:env", "RELEASE_PASSWORD");
            System.out.println("Your new key: " + keys + ". Make a copy of it.");
        }
        if (files.isEmpty()) {
            return;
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

    private static String ask(String what, boolean secret) {
        Console console = System.console();
        if (console != null) {
            String s = secret ? new String(console.readPassword("%s: ", what)) : console.readLine("%s: ", what);
            return s == null ? "" : s;
        }
        JTextField field = secret ? new JPasswordField(25) : new JTextField(25);
        field.addHierarchyListener(e -> SwingUtilities.invokeLater(field::requestFocusInWindow));
        int answer = JOptionPane.showConfirmDialog(null, new Object[] {what, field}, "Sign a module", JOptionPane.OK_CANCEL_OPTION, JOptionPane.PLAIN_MESSAGE);
        if (answer != JOptionPane.OK_OPTION) {
            System.exit(1);
        }
        return secret ? new String(((JPasswordField) field).getPassword()) : field.getText();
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
