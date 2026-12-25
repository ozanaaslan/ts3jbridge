package com.github.ozanaaslan.ts3jbridge.runtime.module;

import com.github.ozanaaslan.ts3jbridge.api.module.ModuleInfo;
import com.github.ozanaaslan.ts3jbridge.runtime.util.MiniJson;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.time.Duration;
import java.util.HexFormat;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;

/**
 * Newer versions of modules, without a place that knows them all: the author names an address in module.json
 * ({@code "updates": "name/repository"} or {@code "https://..."}), and what lies there says which version is the newest. Nobody has to trust that
 * address: the new file counts only if it is signed with the key that the installed one has. Without a request of the user
 * nothing is asked, since the author's server sees who asks.
 */
public final class ModuleUpdates {

    /** @param id of the module, which is installed in the version {@code from} */
    public record Update(String id, String name, String from, String to, String notes, URI file, String sha256) {}

    private static final int MOST_TEXT = 64 << 10;
    private static final long MOST_FILE = 500L << 20;

    private final ModuleManager modules;
    private final HttpClient http = HttpClient.newBuilder().followRedirects(HttpClient.Redirect.NORMAL).connectTimeout(Duration.ofSeconds(10)).build();

    public ModuleUpdates(ModuleManager modules) {
        this.modules = modules;
    }

    /** Whether the author says where updates are. */
    public static boolean offered(ModuleInfo m) {
        return !address(m).isEmpty();
    }

    private static String address(ModuleInfo m) {
        return m.descriptor() instanceof ModuleDescriptorImpl d ? d.updates() : "";
    }

    public static final String PLUGIN = "https://github.com/ozanaaslan/ts3jbridge/releases/latest";

    /** The version of ts3jbridge itself that is newer than this one, if there is one. Takes a while. */
    public static Optional<String> plugin(String now, URI newest) throws IOException {
        try (HttpClient c = HttpClient.newBuilder().followRedirects(HttpClient.Redirect.NEVER).connectTimeout(Duration.ofSeconds(10)).build()) {
            // The address of the newest release leads to the one of its tag; without a release to the list of all.
            HttpResponse<Void> r = c.send(HttpRequest.newBuilder(newest).timeout(Duration.ofSeconds(20)).header("User-Agent", "ts3jbridge").build(),
                    HttpResponse.BodyHandlers.discarding());
            String to = r.headers().firstValue("Location").orElse("");
            if (r.statusCode() / 100 != 3) {
                throw new IOException(newest.getHost() + " answers " + r.statusCode());
            }
            var tag = java.util.regex.Pattern.compile("/releases/tag/v(\\d[\\w.-]*)$").matcher(to);
            return tag.find() && compare(tag.group(1), now) > 0 ? Optional.of(tag.group(1)) : Optional.empty();
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IOException("interrupted");
        }
    }

    /** Asks the author's address. Takes a while. Empty if this is the newest version. */
    public Optional<Update> check(ModuleInfo m) throws IOException {
        ModuleTrust.Report r = modules.trust(m).orElseThrow(() -> new IOException("its file cannot be read"));
        if (r.signature() != ModuleTrust.Signature.SIGNED) {
            throw new IOException(r.signature() == ModuleTrust.Signature.NONE ? "it is not signed, so nobody could tell who made the update" : "its signature is wrong");
        }
        IOException first = null;
        for (URI at : places(address(m), m.descriptor().id())) {
            try {
                return check(m, safe(at));
            } catch (IOException e) {
                first = first == null ? e : first;
            }
        }
        throw first;
    }

    /**
     * Where the description of the newest version may lie. An address that ends with .json is that place. Anything else is a
     * repository, {@code name/repository} one on GitHub, and the description a file of its newest release.
     */
    static List<URI> places(String address, String id) throws IOException {
        try {
            String a = address.matches("[\\w.-]+/[\\w.-]+") ? "https://github.com/" + address : address;
            URI u = URI.create(a);
            if (u.getHost() == null || u.getPath() == null) {
                throw new IOException("the address of its updates is neither a repository nor an https address");
            }
            if (u.getPath().endsWith(".json") || u.getRawQuery() != null) {
                return List.of(u);
            }
            String repo = a.replaceAll("#.*", "").replaceAll("/+$", "").replaceAll("\\.git$", "");
            URI github = URI.create(repo + "/releases/latest/download/" + id + ".json");
            return "github.com".equalsIgnoreCase(u.getHost()) ? List.of(github)
                    : List.of(URI.create(repo + "/releases/download/latest/" + id + ".json"), // Forgejo, Gitea, Codeberg
                            URI.create(repo + "/-/releases/permalink/latest/downloads/" + id + ".json"), github); // GitLab; others
        } catch (IllegalArgumentException e) {
            throw new IOException("the address of its updates is wrong");
        }
    }

    private Optional<Update> check(ModuleInfo m, URI at) throws IOException {
        ByteArrayOutputStream text = new ByteArrayOutputStream();
        get(at, text, MOST_TEXT);
        Object root;
        try {
            root = MiniJson.parse(text.toString(StandardCharsets.UTF_8));
        } catch (RuntimeException e) {
            throw new IOException("there is no description of an update at " + at.getHost());
        }
        if (!(root instanceof Map<?, ?> all) || !m.descriptor().id().equals(all.get("id")) || !(all.get("version") instanceof String version)
                || !(all.get("files") instanceof Map<?, ?> files)) {
            throw new IOException("the description at " + at.getHost() + " is not one of this module");
        }
        if (compare(version, m.descriptor().version()) <= 0) {
            return Optional.empty();
        }
        Object file = files.containsKey(system()) ? files.get(system()) : files.get("any");
        if (!(file instanceof Map<?, ?> f) || !(f.get("url") instanceof String url) || !(f.get("sha256") instanceof String sum)) {
            throw new IOException("version " + version + " is not there for this system");
        }
        String notes = all.get("notes") instanceof String n ? n.substring(0, Math.min(n.length(), 1000)) : "";
        try {
            return Optional.of(new Update(m.descriptor().id(), m.descriptor().name(), m.descriptor().version(), version, notes, safe(at.resolve(url)), sum.toLowerCase(Locale.ROOT)));
        } catch (IllegalArgumentException e) {
            throw new IOException("the address of the file is wrong");
        }
    }

    /** Fetches it, and installs it if it is what it should be. Takes a while. */
    public void install(Update u) throws IOException {
        ModuleInfo m = modules.find(u.id).orElseThrow(() -> new IOException("the module is gone"));
        Path folder = Files.createTempDirectory("ts3jbridge-update");
        Path file = folder.resolve(u.id + (ModuleDescriptorImpl.isScript(m.file()) ? ".js" : ".jar"));
        try {
            MessageDigest d = MessageDigest.getInstance("SHA-256");
            try (OutputStream out = new java.security.DigestOutputStream(Files.newOutputStream(file), d)) {
                get(u.file, out, MOST_FILE);
            }
            if (!HexFormat.of().formatHex(d.digest()).equals(u.sha256)) {
                throw new IOException("the file is not the one that was announced");
            }
            modules.update(u.id, u.to, file);
        } catch (GeneralSecurityException e) {
            throw new IOException(e);
        } finally {
            Files.deleteIfExists(file);
            Files.deleteIfExists(folder);
        }
    }

    /** Only encrypted, except on this computer, for trying it out. */
    private static URI safe(URI u) throws IOException {
        boolean here = "http".equals(u.getScheme()) && ("127.0.0.1".equals(u.getHost()) || "localhost".equals(u.getHost()));
        if (u.getHost() == null || !"https".equals(u.getScheme()) && !here) {
            throw new IOException("the address of its updates is not an https address");
        }
        return u;
    }

    private void get(URI from, OutputStream to, long most) throws IOException {
        try {
            HttpResponse<InputStream> r = http.send(HttpRequest.newBuilder(from).timeout(Duration.ofSeconds(30)).header("User-Agent", "ts3jbridge").build(),
                    HttpResponse.BodyHandlers.ofInputStream());
            try (InputStream in = r.body()) {
                if (r.statusCode() != 200) {
                    throw new IOException(from.getHost() + " answers " + r.statusCode());
                }
                byte[] some = new byte[1 << 16];
                long all = 0;
                for (int n; (n = in.read(some)) > 0;) {
                    all += n;
                    if (all > most) {
                        throw new IOException("what " + from.getHost() + " sends is too large");
                    }
                    to.write(some, 0, n);
                }
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IOException("interrupted");
        }
    }

    private static String system() {
        String os = System.getProperty("os.name", "").toLowerCase(Locale.ROOT);
        return os.startsWith("win") ? "windows" : os.startsWith("mac") ? "mac" : "linux";
    }

    /** Numbers between dots; 1.0-beta comes before 1.0. */
    static int compare(String a, String b) {
        String[] x = a.split("[-+]", 2);
        String[] y = b.split("[-+]", 2);
        String[] p = x[0].split("\\.");
        String[] q = y[0].split("\\.");
        for (int i = 0; i < Math.max(p.length, q.length); i++) {
            String s = (i < p.length ? p[i] : "0").replaceAll("\\D", "");
            String t = (i < q.length ? q[i] : "0").replaceAll("\\D", "");
            int c = new java.math.BigInteger("0" + s).compareTo(new java.math.BigInteger("0" + t));
            if (c != 0) {
                return c;
            }
        }
        return x.length != y.length ? y.length - x.length : x.length == 1 ? 0 : x[1].compareTo(y[1]);
    }
}
