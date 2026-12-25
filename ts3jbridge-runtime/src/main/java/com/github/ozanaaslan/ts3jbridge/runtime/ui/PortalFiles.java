package com.github.ozanaaslan.ts3jbridge.runtime.ui;

import com.github.ozanaaslan.ts3jbridge.api.ui.FilePicker.Request;
import java.io.ByteArrayOutputStream;
import java.io.EOFException;
import java.io.IOException;
import java.net.StandardProtocolFamily;
import java.net.URI;
import java.net.UnixDomainSocketAddress;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.channels.SocketChannel;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.List;
import java.util.UUID;

/**
 * The file dialog of a Linux desktop, over the interface FileChooser of xdg-desktop-portal. Speaks just enough D-Bus for that:
 * the answer only goes to the connection that asked, so a program like gdbus cannot get it.
 */
public final class PortalFiles {

    private static final int CALL = 1;
    private static final int ERROR = 3;
    private static final int SIGNAL = 4;

    private PortalFiles() {}

    /** @return empty if the user cancelled, null if this desktop has no such dialog */
    public static List<Path> show(Request r) throws IOException {
        Path bus = bus();
        if (bus == null) {
            return null;
        }
        try (SocketChannel c = SocketChannel.open(StandardProtocolFamily.UNIX)) {
            c.connect(UnixDomainSocketAddress.of(bus));
            Object uid = Files.getAttribute(Path.of("/proc/self"), "unix:uid");
            write(c, ByteBuffer.wrap(("\0AUTH EXTERNAL " + HexFormat.of().formatHex(uid.toString().getBytes(StandardCharsets.US_ASCII)) + "\r\n").getBytes(StandardCharsets.US_ASCII)));
            if (!line(c).startsWith("OK")) {
                return null;
            }
            write(c, ByteBuffer.wrap("BEGIN\r\n".getBytes(StandardCharsets.US_ASCII)));
            write(c, call(1, "org.freedesktop.DBus", "/org/freedesktop/DBus", "org.freedesktop.DBus", "Hello", "", new Out()));
            write(c, call(2, "org.freedesktop.DBus", "/org/freedesktop/DBus", "org.freedesktop.DBus", "AddMatch", "s",
                    new Out().text("type='signal',interface='org.freedesktop.portal.Request',member='Response'"))); // some portals tell everybody
            String token = "ts3jbridge" + UUID.randomUUID().toString().replace("-", "");
            write(c, call(3, "org.freedesktop.portal.Desktop", "/org/freedesktop/portal/desktop", "org.freedesktop.portal.FileChooser", r.save() ? "SaveFile" : "OpenFile",
                    "ssa{sv}", body(r, token)));
            while (true) {
                Message m = read(c);
                if (m.type == ERROR) {
                    return null; // no portal, or none with this dialog
                }
                if (m.type == SIGNAL && "Response".equals(m.member) && m.path != null && m.path.endsWith("/" + token)) {
                    return files(m.body);
                }
            }
        }
    }

    private static Path bus() {
        String address = System.getenv("DBUS_SESSION_BUS_ADDRESS");
        if (address != null) {
            for (String one : address.split(";")) {
                if (one.startsWith("unix:")) {
                    for (String part : one.substring(5).split(",")) {
                        if (part.startsWith("path=")) {
                            return Path.of(java.net.URLDecoder.decode(part.substring(5).replace("+", "%2B"), StandardCharsets.UTF_8));
                        }
                    }
                }
            }
            return null;
        }
        String run = System.getenv("XDG_RUNTIME_DIR");
        Path usual = run == null ? null : Path.of(run, "bus");
        return usual != null && Files.exists(usual) ? usual : null;
    }

    // ---- what is asked

    private static Out body(Request r, String token) {
        Out b = new Out();
        b.text(""); // the window it belongs to: Qt and Wayland give no name for it
        b.text(r.title());
        int options = b.array(8);
        b.align(8).text("handle_token").signature("s").text(token);
        if (r.many()) {
            b.align(8).text("multiple").signature("b").number(1);
        }
        if (r.start() != null) {
            b.align(8).text("current_name").signature("s").text(r.start().getFileName().toString());
            b.align(8).text("current_folder").signature("ay").bytes((r.start().toAbsolutePath().getParent() + "\0").getBytes(StandardCharsets.UTF_8));
        }
        if (!r.endings().isEmpty()) {
            b.align(8).text("filters").signature("a(sa(us))");
            int filters = b.array(8);
            b.align(8).text(r.kind());
            int patterns = b.array(8);
            for (String e : r.endings()) {
                StringBuilder glob = new StringBuilder("*."); // large letters too
                for (char l : e.toCharArray()) {
                    glob.append(Character.isLetter(l) ? "[" + Character.toLowerCase(l) + Character.toUpperCase(l) + "]" : String.valueOf(l));
                }
                b.align(8).number(0).text(glob.toString());
            }
            b.end(patterns);
            b.end(filters);
        }
        b.end(options);
        return b;
    }

    static List<Path> files(ByteBuffer b) throws IOException {
        if (b.getInt() != 0) {
            return List.of(); // cancelled
        }
        int length = b.getInt();
        align(b, 8);
        int end = b.position() + length;
        while (b.position() < end) {
            align(b, 8);
            String key = text(b);
            String type = signature(b);
            if (key.equals("uris") && type.equals("as")) {
                List<Path> all = new ArrayList<>();
                align(b, 4);
                int list = b.getInt();
                int stop = b.position() + list;
                while (b.position() < stop) {
                    URI uri = URI.create(text(b));
                    if ("file".equals(uri.getScheme())) {
                        all.add(Path.of(uri.getPath()));
                    }
                }
                return all;
            }
            skip(b, new int[1], type);
        }
        throw new IOException("The desktop did not say which file");
    }

    // ---- D-Bus

    private record Message(int type, String path, String member, ByteBuffer body) {}

    private static ByteBuffer call(int serial, String to, String path, String on, String member, String signature, Out body) {
        Out h = new Out();
        h.out.write('l');
        h.out.write(CALL);
        h.out.write(0);
        h.out.write(1);
        h.number(body.out.size()).number(serial);
        int fields = h.array(8);
        h.align(8).field(1).signature("o").text(path);
        h.align(8).field(2).signature("s").text(on);
        h.align(8).field(3).signature("s").text(member);
        h.align(8).field(6).signature("s").text(to);
        if (!signature.isEmpty()) {
            h.align(8).field(8).signature("g").signature(signature);
        }
        h.end(fields);
        h.align(8);
        h.out.writeBytes(body.out.toByteArray());
        return ByteBuffer.wrap(h.out.toByteArray());
    }

    private static Message read(SocketChannel c) throws IOException {
        ByteBuffer start = full(c, 16);
        if (start.get(0) != 'l') {
            throw new IOException("Unknown byte order");
        }
        int body = start.getInt(4);
        int fields = start.getInt(12);
        if (body < 0 || fields < 0 || body > 1 << 24 || fields > 1 << 20) {
            throw new IOException("Too long");
        }
        ByteBuffer h = full(c, (fields + 7) / 8 * 8); // begins at 16, so the gaps are the same as from 0
        String path = null;
        String member = null;
        while (h.position() < fields) {
            align(h, 8);
            int what = h.get();
            String type = signature(h);
            if (type.equals("u")) {
                align(h, 4);
                h.getInt();
            } else {
                String value = type.equals("g") ? signature(h) : text(h);
                path = what == 1 ? value : path;
                member = what == 3 ? value : member;
            }
        }
        return new Message(start.get(1), path, member, full(c, body));
    }

    private static String line(SocketChannel c) throws IOException {
        StringBuilder s = new StringBuilder();
        while (s.length() < 1000 && s.indexOf("\r\n") < 0) {
            s.append((char) full(c, 1).get());
        }
        return s.toString();
    }

    private static ByteBuffer full(SocketChannel c, int bytes) throws IOException {
        ByteBuffer b = ByteBuffer.allocate(bytes).order(ByteOrder.LITTLE_ENDIAN);
        while (b.hasRemaining()) {
            if (c.read(b) < 0) {
                throw new EOFException();
            }
        }
        return b.flip();
    }

    private static void write(SocketChannel c, ByteBuffer b) throws IOException {
        while (b.hasRemaining()) {
            c.write(b);
        }
    }

    private static void align(ByteBuffer b, int to) {
        b.position((b.position() + to - 1) / to * to);
    }

    private static String text(ByteBuffer b) {
        align(b, 4);
        byte[] t = new byte[b.getInt()];
        b.get(t).get();
        return new String(t, StandardCharsets.UTF_8);
    }

    private static String signature(ByteBuffer b) {
        byte[] t = new byte[b.get() & 0xff];
        b.get(t).get();
        return new String(t, StandardCharsets.US_ASCII);
    }

    /** Goes over one value of any type; other desktops put other things beside the files. */
    private static void skip(ByteBuffer b, int[] at, String type) throws IOException {
        char t = type.charAt(at[0]++);
        switch (t) {
            case 'y' -> b.get();
            case 'n', 'q' -> {
                align(b, 2);
                b.getShort();
            }
            case 'b', 'i', 'u', 'h' -> {
                align(b, 4);
                b.getInt();
            }
            case 'x', 't', 'd' -> {
                align(b, 8);
                b.getLong();
            }
            case 's', 'o' -> text(b);
            case 'g' -> signature(b);
            case 'v' -> skip(b, new int[1], signature(b));
            case 'a' -> {
                align(b, 4);
                int length = b.getInt();
                char of = type.charAt(at[0]);
                align(b, "xtd({".indexOf(of) >= 0 ? 8 : "gvy".indexOf(of) >= 0 ? 1 : "nq".indexOf(of) >= 0 ? 2 : 4);
                b.position(b.position() + length);
                over(type, at);
            }
            case '(', '{' -> {
                align(b, 8);
                while (type.charAt(at[0]) != ')' && type.charAt(at[0]) != '}') {
                    skip(b, at, type);
                }
                at[0]++;
            }
            default -> throw new IOException("Unknown type " + t);
        }
    }

    private static void over(String type, int[] at) {
        char t = type.charAt(at[0]++);
        if (t == 'a') {
            over(type, at);
        } else if (t == '(' || t == '{') {
            while (type.charAt(at[0]) != ')' && type.charAt(at[0]) != '}') {
                over(type, at);
            }
            at[0]++;
        }
    }

    private static final class Out {
        final ByteArrayOutputStream out = new ByteArrayOutputStream();
        private final List<int[]> lengths = new ArrayList<>();

        Out align(int to) {
            while (out.size() % to != 0) {
                out.write(0);
            }
            return this;
        }

        Out field(int code) {
            out.write(code);
            return this;
        }

        Out number(int n) {
            align(4);
            for (int i = 0; i < 4; i++) {
                out.write(n >> 8 * i);
            }
            return this;
        }

        Out text(String s) {
            byte[] b = s.replace("\0", "").getBytes(StandardCharsets.UTF_8);
            number(b.length);
            out.writeBytes(b);
            out.write(0);
            return this;
        }

        Out signature(String s) {
            out.write(s.length());
            out.writeBytes(s.getBytes(StandardCharsets.US_ASCII));
            out.write(0);
            return this;
        }

        Out bytes(byte[] b) {
            number(b.length);
            out.writeBytes(b);
            return this;
        }

        /** The length is only known at the {@link #end}. */
        int array(int align) {
            number(0);
            int at = out.size() - 4;
            align(align);
            lengths.add(new int[] {at, out.size()});
            return lengths.size() - 1;
        }

        void end(int array) {
            int[] a = lengths.get(array);
            int length = out.size() - a[1];
            byte[] all = out.toByteArray();
            ByteBuffer.wrap(all).order(ByteOrder.LITTLE_ENDIAN).putInt(a[0], length);
            out.reset();
            out.writeBytes(all);
        }
    }
}
