package com.github.ozanaaslan.ts3jbridge.qt;

import com.github.ozanaaslan.ts3jbridge.api.ui.ClassInfo;
import com.github.ozanaaslan.ts3jbridge.api.ui.MethodInfo;
import com.github.ozanaaslan.ts3jbridge.api.ui.PropertyInfo;
import io.qt.core.QByteArray;
import io.qt.core.QMetaMethod;
import io.qt.core.QMetaObject;
import io.qt.core.QMetaProperty;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/** Builds {@link ClassInfo} from a {@link QMetaObject} (UI thread); cached per class name. */
final class MetaInfo {

    private static final Map<String, ClassInfo> CACHE = new ConcurrentHashMap<>();

    private MetaInfo() {}

    static ClassInfo of(QMetaObject mo) {
        return CACHE.computeIfAbsent(mo.className(), k -> build(mo));
    }

    static List<String> hierarchy(QMetaObject mo) {
        List<String> out = new ArrayList<>();
        for (QMetaObject c = mo; c != null; c = c.superClass()) {
            out.add(c.className());
        }
        return List.copyOf(out);
    }

    private static ClassInfo build(QMetaObject mo) {
        List<String> hierarchy = hierarchy(mo);
        List<MethodInfo> methods = new ArrayList<>();
        for (int i = 0; i < mo.methodCount(); i++) {
            QMetaMethod m = mo.method(i);
            if (m == null || !m.isValid()) {
                continue;
            }
            methods.add(new MethodInfo(
                    declaring(mo, i, true),
                    kind(m),
                    text(m.name()),
                    text(m.cppMethodSignature()),
                    texts(m.parameterTypes()),
                    texts(m.parameterNames()),
                    m.typeName() == null || m.typeName().isEmpty() ? "void" : m.typeName(),
                    m.access().name().toLowerCase()));
        }
        // Most derived class first, then signals, slots, methods; source order within.
        methods.sort(Comparator.comparingInt((MethodInfo m) -> hierarchy.indexOf(m.declaringClass())).thenComparing(MethodInfo::kind));
        List<PropertyInfo> properties = new ArrayList<>();
        for (int i = 0; i < mo.propertyCount(); i++) {
            QMetaProperty p = mo.property(i);
            if (p == null) {
                continue;
            }
            String notify = "";
            if (p.hasNotifySignal()) {
                QMetaMethod n = p.notifySignal();
                notify = n == null ? "" : text(n.name());
            }
            properties.add(new PropertyInfo(declaring(mo, i, false), p.name(), String.valueOf(p.typeName()),
                    p.isReadable(), p.isWritable(), notify));
        }
        properties.sort(Comparator.comparingInt((PropertyInfo p) -> hierarchy.indexOf(p.declaringClass())));
        return new ClassInfo(mo.className(), hierarchy, List.copyOf(methods), List.copyOf(properties));
    }

    private static String declaring(QMetaObject mo, int index, boolean method) {
        for (QMetaObject c = mo; c != null; c = c.superClass()) {
            if (index >= (method ? c.methodOffset() : c.propertyOffset())) {
                return c.className();
            }
        }
        return mo.className();
    }

    private static MethodInfo.Kind kind(QMetaMethod m) {
        return switch (m.methodType()) {
            case Signal -> MethodInfo.Kind.SIGNAL;
            case Slot -> MethodInfo.Kind.SLOT;
            case Constructor -> MethodInfo.Kind.CONSTRUCTOR;
            default -> MethodInfo.Kind.METHOD;
        };
    }

    static String text(QByteArray b) {
        return b == null ? "" : new String(b.toByteArray(), StandardCharsets.UTF_8);
    }

    private static List<String> texts(List<QByteArray> list) {
        List<String> out = new ArrayList<>(list.size());
        for (QByteArray b : list) {
            out.add(text(b));
        }
        return List.copyOf(out);
    }

    /**
     * The method of {@code mo} named by {@code nameOrSignature}, limited to {@code kinds}. With a
     * plain name and several overloads, the one taking {@code argCount} arguments wins
     * ({@code argCount < 0}: the one with the most parameters, for signals).
     */
    static QMetaMethod find(QMetaObject mo, String nameOrSignature, int argCount, QMetaMethod.MethodType... kinds) {
        String wanted = nameOrSignature.replace(" ", "");
        boolean bySignature = wanted.indexOf('(') >= 0;
        QMetaMethod best = null;
        for (int i = mo.methodCount() - 1; i >= 0; i--) { // derived classes first
            QMetaMethod m = mo.method(i);
            if (m == null || !m.isValid() || !isKind(m, kinds)) {
                continue;
            }
            if (bySignature) {
                if (text(m.cppMethodSignature()).replace(" ", "").equals(wanted)) { // both sides without spaces: "const T*"
                    return m;
                }
            } else if (text(m.name()).equals(wanted)) {
                if (argCount >= 0 && m.parameterCount() == argCount) {
                    return m;
                }
                if (argCount < 0 && (best == null || m.parameterCount() > best.parameterCount())) {
                    best = m;
                }
            }
        }
        return best;
    }

    private static boolean isKind(QMetaMethod m, QMetaMethod.MethodType... kinds) {
        for (QMetaMethod.MethodType k : kinds) {
            if (m.methodType() == k) {
                return true;
            }
        }
        return false;
    }
}
