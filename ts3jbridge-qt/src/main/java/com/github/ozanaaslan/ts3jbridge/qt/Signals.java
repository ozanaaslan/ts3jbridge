package com.github.ozanaaslan.ts3jbridge.qt;

import com.github.ozanaaslan.ts3jbridge.api.ui.SignalEvent;
import com.github.ozanaaslan.ts3jbridge.api.ui.SignalHandler;
import io.qt.core.QMetaMethod;
import io.qt.core.QMetaObject;
import io.qt.core.QObject;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/**
 * Connects a client signal, found by name at runtime, to a Java handler.
 *
 * <p>QtJambi connects a signal of unknown type only to a named method of a receiver object
 * ({@code AbstractSignal.connect(receiver, "method(...)")}), so {@link Receiver} has one public
 * method per argument count. As everywhere in this layer, no lambda is handed to QtJambi.
 */
final class Signals {

    private Signals() {}

    /** A connection; {@link #disconnect()} may be called more than once. UI thread. */
    interface Link {
        Link NONE = () -> {};

        void disconnect();
    }

    /** The method spec format QtJambi accepted last time (they are tried in order). */
    private static volatile int workingFormat = -1;

    /** UI thread: connects {@code handler} to {@code signal} of {@code sender}; throws if there is no such signal. */
    static Link connect(QtObjects objects, QObject sender, String signal, SignalHandler handler) {
        QMetaMethod m = MetaInfo.find(sender.metaObject(), signal, -1, QMetaMethod.MethodType.Signal);
        if (m == null) {
            throw new IllegalArgumentException("no signal '" + signal + "' on " + sender.metaObject().className());
        }
        int n = m.parameterCount();
        if (n > Receiver.MAX_ARGS) {
            throw new IllegalArgumentException("signals with more than " + Receiver.MAX_ARGS + " arguments are not supported");
        }
        String signature = MetaInfo.text(m.cppMethodSignature());
        Receiver receiver = new Receiver(objects, objects.wrap(sender), signature, handler);
        QMetaObject.AbstractSignal s = m.toSignal(sender);
        if (s == null) {
            throw new IllegalStateException("QtJambi has no signal object for " + signature);
        }
        List<String> formats = formats(n);
        List<String> errors = new ArrayList<>();
        int start = Math.max(workingFormat, 0);
        for (int k = 0; k < formats.size(); k++) {
            int f = (start + k) % formats.size();
            try {
                QMetaObject.Connection c = s.connect(receiver, formats.get(f));
                if (c != null && c.isConnected()) {
                    workingFormat = f;
                    return () -> {
                        receiver.active = false;
                        if (!sender.isDisposed()) {
                            s.disconnect(c);
                        }
                    };
                }
                errors.add(formats.get(f) + ": not connected");
            } catch (RuntimeException e) {
                errors.add(formats.get(f) + ": " + e.getMessage());
            }
        }
        throw new IllegalStateException("cannot connect to " + signature + " (" + String.join("; ", errors) + ")");
    }

    private static List<String> formats(int n) {
        String[] simple = new String[n];
        String[] qualified = new String[n];
        Arrays.fill(simple, "Object");
        Arrays.fill(qualified, "java.lang.Object");
        String name = "fire" + n;
        return List.of(
                name + "(" + String.join(",", simple) + ")",
                name + "(" + String.join(",", qualified) + ")",
                name);
    }

    /** Receives one signal; public so QtJambi can reach it reflectively. */
    public static final class Receiver {
        static final int MAX_ARGS = 9;

        private final QtObjects objects;
        private final QtClientObject sender;
        private final String signature;
        private final SignalHandler handler;
        volatile boolean active = true;

        Receiver(QtObjects objects, QtClientObject sender, String signature, SignalHandler handler) {
            this.objects = objects;
            this.sender = sender;
            this.signature = signature;
            this.handler = handler;
        }

        private void fire(Object... args) {
            if (!active || objects.owner.removed) {
                return;
            }
            List<Object> converted = new ArrayList<>(args.length);
            for (Object a : args) {
                converted.add(Values.toJava(objects, a));
            }
            SignalEvent event = new SignalEvent(sender, signature, java.util.Collections.unmodifiableList(converted));
            try {
                handler.handle(event);
            } catch (Throwable t) {
                objects.owner.logger.error("Handler for {} failed", signature, t);
            }
        }

        public void fire0() { fire(); }
        public void fire1(Object a) { fire(a); }
        public void fire2(Object a, Object b) { fire(a, b); }
        public void fire3(Object a, Object b, Object c) { fire(a, b, c); }
        public void fire4(Object a, Object b, Object c, Object d) { fire(a, b, c, d); }
        public void fire5(Object a, Object b, Object c, Object d, Object e) { fire(a, b, c, d, e); }
        public void fire6(Object a, Object b, Object c, Object d, Object e, Object f) { fire(a, b, c, d, e, f); }
        public void fire7(Object a, Object b, Object c, Object d, Object e, Object f, Object g) { fire(a, b, c, d, e, f, g); }
        public void fire8(Object a, Object b, Object c, Object d, Object e, Object f, Object g, Object h) { fire(a, b, c, d, e, f, g, h); }
        public void fire9(Object a, Object b, Object c, Object d, Object e, Object f, Object g, Object h, Object i) { fire(a, b, c, d, e, f, g, h, i); }
    }
}
