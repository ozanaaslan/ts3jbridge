package com.github.ozanaaslan.ts3jbridge.runtime.internal;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;

/** Reads one table of an SQLite file, so that no library is needed for it. Rows hold texts, whole numbers, or null for the rest. */
final class SqliteTable {

    private static final byte[] MAGIC = "SQLite format 3\0".getBytes(StandardCharsets.US_ASCII);
    private static final int LEAF = 13;
    private static final int INNER = 5;

    private final ByteBuffer file;
    private final int size;
    private final int usable;
    private int pages; // seen; more than the file has means that it is damaged

    private SqliteTable(byte[] data) throws IOException {
        if (data.length < 512 || !java.util.Arrays.equals(MAGIC, 0, MAGIC.length, data, 0, MAGIC.length)) {
            throw new IOException("Not an SQLite file");
        }
        file = ByteBuffer.wrap(data);
        int s = file.getShort(16) & 0xffff;
        size = s == 1 ? 65536 : s;
        usable = size - (file.get(20) & 0xff);
        if (size < 512 || file.getInt(56) != 1) {
            throw new IOException("Unexpected kind of SQLite file");
        }
    }

    /** @return the rows, none if there is no such table */
    static List<Object[]> read(byte[] data, String name) throws IOException {
        try {
            SqliteTable t = new SqliteTable(data);
            for (Object[] r : t.rows(1)) {
                if ("table".equals(r[0]) && name.equalsIgnoreCase(String.valueOf(r[1])) && r[3] instanceof Long root) {
                    return t.rows(Math.toIntExact(root));
                }
            }
            return List.of();
        } catch (RuntimeException e) {
            throw new IOException("The SQLite file is damaged or being written", e);
        }
    }

    private List<Object[]> rows(int page) {
        List<Object[]> all = new ArrayList<>();
        pages = 0;
        walk(page, all);
        return all;
    }

    private void walk(int page, List<Object[]> to) {
        if (++pages > file.capacity() / size) {
            throw new IllegalStateException("pages in a circle");
        }
        int base = Math.multiplyExact(page - 1, size);
        int head = page == 1 ? 100 : base;
        int kind = file.get(head);
        int cells = file.getShort(head + 3) & 0xffff;
        if (kind == INNER) {
            for (int i = 0; i < cells; i++) {
                walk(file.getInt(base + (file.getShort(head + 12 + 2 * i) & 0xffff)), to);
            }
            walk(file.getInt(head + 8), to);
        } else if (kind == LEAF) {
            for (int i = 0; i < cells; i++) {
                Number length = new Number(file, base + (file.getShort(head + 8 + 2 * i) & 0xffff));
                Number id = new Number(file, length.next);
                to.add(row(payload(id.next, Math.toIntExact(length.value))));
            }
        } else {
            throw new IllegalStateException("page of kind " + kind);
        }
    }

    /** Long rows go on in pages of their own. */
    private byte[] payload(int at, int length) {
        if (length < 0 || length > file.capacity()) {
            throw new IllegalStateException("length " + length);
        }
        byte[] out = new byte[length];
        int most = usable - 35;
        int here = length;
        if (length > most) {
            int least = (usable - 12) * 32 / 255 - 23;
            int k = least + (length - least) % (usable - 4);
            here = k <= most ? k : least;
        }
        file.get(at, out, 0, here);
        int next = here < length ? file.getInt(at + here) : 0;
        while (here < length) {
            int base = Math.multiplyExact(next - 1, size);
            int n = Math.min(usable - 4, length - here);
            file.get(base + 4, out, here, n);
            here += n;
            next = file.getInt(base);
        }
        return out;
    }

    private static Object[] row(byte[] data) {
        ByteBuffer b = ByteBuffer.wrap(data);
        Number head = new Number(b, 0);
        int at = head.next;
        int from = Math.toIntExact(head.value);
        List<Object> row = new ArrayList<>();
        while (at < head.value) {
            Number kind = new Number(b, at);
            at = kind.next;
            int k = Math.toIntExact(kind.value);
            int length = k >= 12 ? (k - 12) / 2 : k == 5 ? 6 : k == 6 || k == 7 ? 8 : k < 5 ? k : 0;
            if (k >= 13 && k % 2 == 1) {
                row.add(new String(data, from, length, StandardCharsets.UTF_8));
            } else if (k >= 1 && k <= 6) {
                long v = data[from];
                for (int i = 1; i < length; i++) {
                    v = v << 8 | data[from + i] & 0xff;
                }
                row.add(v);
            } else {
                row.add(k == 8 ? (Object) 0L : k == 9 ? (Object) 1L : null);
            }
            from += length;
        }
        return row.toArray();
    }

    /** A number of one to nine bytes, and where it ends. */
    private static final class Number {
        final long value;
        final int next;

        Number(ByteBuffer in, int at) {
            long v = 0;
            int i = 0;
            while (true) {
                int b = in.get(at + i) & 0xff;
                i++;
                if (i == 9) {
                    v = v << 8 | b;
                    break;
                }
                v = v << 7 | b & 0x7f;
                if (b < 0x80) {
                    break;
                }
            }
            value = v;
            next = at + i;
        }
    }
}
