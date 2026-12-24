package com.github.ozanaaslan.ts3jbridge.runtime.log;

import com.github.ozanaaslan.ts3jbridge.api.log.Logger;
import java.io.ByteArrayOutputStream;
import java.io.OutputStream;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;

/**
 * Sends {@code System.out} / {@code System.err} to the ts3jbridge log: inside TeamSpeak there is
 * no console, so module prints and library warnings (for example from QtJambi) would be lost.
 */
final class StreamCapture {

    private final PrintStream originalOut = System.out;
    private final PrintStream originalErr = System.err;
    private final PrintStream out;
    private final PrintStream err;

    StreamCapture(Logger stdout, Logger stderr) {
        out = new PrintStream(new LineStream(stdout, Logger.Level.INFO), true, StandardCharsets.UTF_8);
        err = new PrintStream(new LineStream(stderr, Logger.Level.WARN), true, StandardCharsets.UTF_8);
        System.setOut(out);
        System.setErr(err);
    }

    void restore() {
        if (System.out == out) {
            System.setOut(originalOut);
        }
        if (System.err == err) {
            System.setErr(originalErr);
        }
    }

    private static final class LineStream extends OutputStream {
        private final Logger logger;
        private final Logger.Level level;
        private final ByteArrayOutputStream line = new ByteArrayOutputStream();

        LineStream(Logger logger, Logger.Level level) {
            this.logger = logger;
            this.level = level;
        }

        @Override
        public synchronized void write(int b) {
            if (b == '\n') {
                flushLine();
            } else if (b != '\r') {
                line.write(b);
            }
        }

        @Override
        public synchronized void write(byte[] b, int off, int len) {
            for (int i = off; i < off + len; i++) {
                write(b[i]);
            }
        }

        @Override
        public synchronized void flush() {
            // lines are emitted on '\n'
        }

        private void flushLine() {
            String text = line.toString(StandardCharsets.UTF_8);
            line.reset();
            if (!text.isBlank()) {
                if (level == Logger.Level.WARN) {
                    logger.warn("{}", text);
                } else {
                    logger.info("{}", text);
                }
            }
        }
    }
}
