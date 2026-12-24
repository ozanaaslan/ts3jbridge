package com.github.ozanaaslan.ts3jbridge.qt;

import io.qt.core.QByteArray;
import io.qt.core.QMetaMethod;
import io.qt.core.QObject;

/** Converts values between the module's view (see {@code ClientObject}) and QtJambi. UI thread. */
final class Values {

    private Values() {}

    /** A value coming from the client: client objects become handles, byte arrays become strings. */
    static Object toJava(QtObjects objects, Object v) {
        if (v instanceof QObject q) {
            return q.isDisposed() ? null : objects.wrap(q);
        }
        if (v instanceof QByteArray b) {
            return MetaInfo.text(b);
        }
        return v;
    }

    /** Arguments for calling {@code m}: handles become their objects, numbers are fitted to the parameter type. */
    static Object[] toQt(QMetaMethod m, Object[] args) {
        Object[] out = new Object[args.length];
        for (int i = 0; i < args.length; i++) {
            Class<?> type = null;
            try {
                type = m.parameterClassType(i);
            } catch (RuntimeException ignored) {
                // unknown C++ type: pass the value as it is
            }
            out[i] = toQt(type, args[i]);
        }
        return out;
    }

    static Object toQt(Class<?> type, Object v) {
        if (v instanceof QtClientObject h) {
            return h.qobject;
        }
        if (type == null || v == null) {
            return v;
        }
        if (v instanceof Number n) {
            if (type == long.class || type == Long.class) {
                return n.longValue();
            }
            if (type == int.class || type == Integer.class) {
                return n.intValue();
            }
            if (type == double.class || type == Double.class) {
                return n.doubleValue();
            }
            if (type == float.class || type == Float.class) {
                return n.floatValue();
            }
            if (type == short.class || type == Short.class) {
                return n.shortValue();
            }
            if (type == byte.class || type == Byte.class) {
                return n.byteValue();
            }
        }
        if (v instanceof String s) {
            if (type == QByteArray.class) {
                return new QByteArray(s);
            }
            if (type == boolean.class || type == Boolean.class) {
                return Boolean.parseBoolean(s);
            }
        }
        return v;
    }
}
