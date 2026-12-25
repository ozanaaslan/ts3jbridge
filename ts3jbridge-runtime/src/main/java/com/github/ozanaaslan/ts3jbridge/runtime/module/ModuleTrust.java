package com.github.ozanaaslan.ts3jbridge.runtime.module;

import com.github.ozanaaslan.ts3jbridge.api.log.Logger;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.CodeSigner;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.security.cert.Certificate;
import java.security.cert.X509Certificate;
import java.time.LocalDate;
import java.util.Arrays;
import java.util.Enumeration;
import java.util.HashSet;
import java.util.HexFormat;
import java.util.Map;
import java.util.Optional;
import java.util.Properties;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.jar.JarEntry;
import java.util.jar.JarFile;

/**
 * What can be said about the file of a module: its checksum, to compare with the one its author published, and who signed
 * it with {@code jarsigner}. The key is remembered when a module is seen first, so an update by somebody else is noticed.
 * The name in a signature is only what the signer calls themself. A module may do everything the user may, also change
 * what is written here: this finds exchanged files, not what a running module does.
 */
public final class ModuleTrust {

    public enum Signature {
        /** Nobody says who made it. */
        NONE,
        SIGNED,
        /** Signed, but not by the key of the version before, or not signed any more. */
        OTHER_KEY,
        /** Changed after it was signed. */
        BROKEN
    }

    /**
     * @param signer what the signer calls themself, empty without a signature
     * @param key SHA-256 of the signer's certificate, empty without a signature
     * @param changed since when it is another file than before, empty if it is the first one
     */
    public record Report(String sha256, Signature signature, String signer, String key, String changed) {}

    private record Seen(long size, long time, Report report) {}

    private record Signed(Signature state, String signer, String key) {}

    private static final Signed UNSIGNED = new Signed(Signature.NONE, "", "");

    private final Path file;
    private final Logger logger;
    private final Properties known = new Properties();
    private final Map<Path, Seen> seen = new ConcurrentHashMap<>();

    ModuleTrust(Path file, Logger logger) {
        this.file = file;
        this.logger = logger;
        if (Files.exists(file)) {
            try (InputStream in = Files.newInputStream(file)) {
                known.load(in);
            } catch (IOException | IllegalArgumentException e) {
                logger.warn("Cannot read {}: {}", file.getFileName(), e.toString());
            }
        }
    }

    /** Reads the whole file, unless it is the same as last time. */
    synchronized Optional<Report> look(String id, Path module) {
        try {
            long size = Files.size(module);
            long time = Files.getLastModifiedTime(module).toMillis();
            Seen before = seen.get(module);
            if (before != null && before.size == size && before.time == time) {
                return Optional.of(before.report);
            }
            String sum = sum(module);
            Signed s = module.toString().endsWith(".js") ? UNSIGNED : signed(module);
            String oldSum = known.getProperty(id + ".sha256", "");
            String key = known.getProperty(id + ".key", "");
            if (!oldSum.equals(sum)) {
                if (!oldSum.isEmpty()) {
                    known.setProperty(id + ".changed", LocalDate.now().toString());
                    logger.info("The file of {} is another one than before", id);
                }
                known.setProperty(id + ".sha256", sum);
            }
            Signature state = s.state;
            if (key.isEmpty() && state == Signature.SIGNED) {
                known.setProperty(id + ".key", s.key);
            } else if (!key.isEmpty() && !key.equals(s.key) && state != Signature.BROKEN) {
                state = Signature.OTHER_KEY;
            }
            if (state == Signature.BROKEN || state == Signature.OTHER_KEY) {
                logger.warn(state == Signature.BROKEN ? "{} was changed after it was signed" : "{} is not signed with the key of the version before", id);
            }
            save();
            Report r = new Report(sum, state, s.signer, s.key, known.getProperty(id + ".changed", ""));
            seen.put(module, new Seen(size, time, r));
            return Optional.of(r);
        } catch (IOException | GeneralSecurityException e) {
            logger.debug("Checksum of {}: {}", id, e.toString());
            return Optional.empty();
        }
    }

    /**
     * Before a file takes the place of a module.
     *
     * @throws IOException if it was changed after it was signed, or if it is not signed with the key of the version before
     */
    synchronized void require(String id, Path module) throws IOException {
        Signed s;
        try {
            s = module.toString().endsWith(".js") ? UNSIGNED : signed(module);
        } catch (GeneralSecurityException e) {
            throw new IOException(e);
        }
        String key = known.getProperty(id + ".key", "");
        if (s.state == Signature.BROKEN) {
            throw new IOException("it was changed after it was signed");
        }
        if (!key.isEmpty() && !key.equals(s.key)) {
            throw new IOException("it is not signed by the author of the installed version. If that is right, remove the module first");
        }
    }

    /** The user removed it: whoever installs one with this id later begins anew. */
    synchronized void forget(String id) {
        for (String what : new String[] {".sha256", ".key", ".changed"}) {
            known.remove(id + what);
        }
        seen.clear();
        save();
    }

    private void save() {
        try {
            Files.createDirectories(file.getParent());
            try (var out = Files.newBufferedWriter(file)) {
                known.store(out, "Files of modules and the keys they were signed with, as seen first");
            }
        } catch (IOException e) {
            logger.warn("Cannot write {}: {}", file.getFileName(), e.toString());
        }
    }

    private static String sum(Path file) throws IOException, GeneralSecurityException {
        MessageDigest d = MessageDigest.getInstance("SHA-256");
        try (InputStream in = Files.newInputStream(file)) {
            byte[] some = new byte[1 << 16];
            for (int n; (n = in.read(some)) > 0;) {
                d.update(some, 0, n);
            }
        }
        return HexFormat.of().formatHex(d.digest());
    }

    /** Signed only counts if one key covers every file in it. */
    private static Signed signed(Path jar) throws IOException, GeneralSecurityException {
        Set<Certificate> all = null;
        byte[] some = new byte[1 << 16];
        try (JarFile f = new JarFile(jar.toFile(), true)) {
            boolean claims = f.stream().anyMatch(e -> e.getName().matches("(?i)META-INF/[^/]+\\.SF"));
            if (!claims) {
                return UNSIGNED;
            }
            for (Enumeration<JarEntry> e = f.entries(); e.hasMoreElements();) {
                JarEntry entry = e.nextElement();
                String name = entry.getName();
                if (entry.isDirectory() || name.matches("(?i)META-INF/(MANIFEST\\.MF|SIG-[^/]*|[^/]+\\.(SF|RSA|DSA|EC))")) {
                    continue;
                }
                try (InputStream in = f.getInputStream(entry)) {
                    while (in.read(some) >= 0) {
                        // the signature is checked while reading
                    }
                }
                CodeSigner[] signers = entry.getCodeSigners();
                if (signers == null) {
                    return new Signed(Signature.BROKEN, "", "");
                }
                Set<Certificate> of = new HashSet<>();
                Arrays.stream(signers).forEach(s -> of.add(s.getSignerCertPath().getCertificates().get(0)));
                if (all == null) {
                    all = of;
                } else {
                    all.retainAll(of);
                }
            }
        } catch (SecurityException e) {
            return new Signed(Signature.BROKEN, "", "");
        }
        if (all == null || all.isEmpty()) {
            return new Signed(Signature.BROKEN, "", "");
        }
        Certificate c = all.iterator().next();
        String name = c instanceof X509Certificate x ? x.getSubjectX500Principal().getName() : "";
        return new Signed(Signature.SIGNED, name, HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(c.getEncoded())));
    }
}
