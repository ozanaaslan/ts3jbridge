package com.github.ozanaaslan.ts3jbridge.runtime.ui;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.io.ByteArrayOutputStream;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.List;
import org.junit.jupiter.api.Test;

class PortalFilesTest {

    private final ByteArrayOutputStream out = new ByteArrayOutputStream();

    private void number(int n) {
        while (out.size() % 4 != 0) {
            out.write(0);
        }
        out.writeBytes(ByteBuffer.allocate(4).order(ByteOrder.LITTLE_ENDIAN).putInt(n).array());
    }

    private void text(String s) {
        byte[] b = s.getBytes(StandardCharsets.UTF_8);
        number(b.length);
        out.writeBytes(b);
        out.write(0);
    }

    private void signature(String s) {
        out.write(s.length());
        out.writeBytes(s.getBytes(StandardCharsets.UTF_8));
        out.write(0);
    }

    @Test
    void theAnswerOfADesktopIsRead() throws Exception {
        number(0);
        number(1000); // more than there is: it stops at the files
        text("current_filter"); // desktops put this beside the files
        signature("(sa(us))");
        while (out.size() % 8 != 0) {
            out.write(0);
        }
        text("Sounds");
        number(14);
        while (out.size() % 8 != 0) {
            out.write(0);
        }
        number(0);
        text("*.mp3");
        while (out.size() % 8 != 0) {
            out.write(0);
        }
        text("uris");
        signature("as");
        String uri = "file:///home/kim/a%20b%C3%BC.mp3";
        number(4 + uri.length() + 1);
        text(uri);
        assertEquals(List.of(Path.of("/home/kim/a b\u00fc.mp3")), PortalFiles.files(ByteBuffer.wrap(out.toByteArray()).order(ByteOrder.LITTLE_ENDIAN)));
        assertEquals(List.of(), PortalFiles.files(ByteBuffer.wrap(new byte[] {1, 0, 0, 0}).order(ByteOrder.LITTLE_ENDIAN)));
    }
}
