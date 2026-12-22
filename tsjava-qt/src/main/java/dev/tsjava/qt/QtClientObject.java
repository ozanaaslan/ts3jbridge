package dev.tsjava.qt;

import dev.tsjava.api.event.Subscription;
import dev.tsjava.api.ui.ClassInfo;
import dev.tsjava.api.ui.ClientObject;
import dev.tsjava.api.ui.SignalHandler;
import dev.tsjava.qt.QtUiProvider.Element;
import io.qt.core.QMetaMethod;
import io.qt.core.QMetaProperty;
import io.qt.core.QObject;
import io.qt.core.QPoint;
import io.qt.core.QRect;
import io.qt.widgets.QRubberBand;
import io.qt.widgets.QWidget;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;

/** {@link ClientObject} for one QObject. Created on the UI thread. */
final class QtClientObject implements ClientObject {

    private final QtObjects objects;
    final QObject qobject;
    private final String className;
    private final String objectName;
    private final List<String> hierarchy;
    private final ClassInfo classInfo;

    QtClientObject(QtObjects objects, QObject qobject) {
        this.objects = objects;
        this.qobject = qobject;
        this.className = qobject.metaObject().className();
        String name = qobject.objectName();
        this.objectName = name == null ? "" : name;
        this.hierarchy = MetaInfo.hierarchy(qobject.metaObject());
        this.classInfo = MetaInfo.of(qobject.metaObject());
    }

    @Override
    public String className() {
        return className;
    }

    @Override
    public String objectName() {
        return objectName;
    }

    @Override
    public List<String> classHierarchy() {
        return hierarchy;
    }

    @Override
    public ClassInfo classInfo() {
        return classInfo;
    }

    @Override
    public boolean isAlive() {
        return !qobject.isDisposed();
    }

    /** UI thread: the object, or an exception if the client deleted it. */
    private QObject live() {
        if (qobject.isDisposed()) {
            throw new IllegalStateException(className + " no longer exists");
        }
        return qobject;
    }

    @Override
    public CompletableFuture<Object> invoke(String method, Object... args) {
        Object[] given = args == null ? new Object[0] : args.clone();
        return objects.onUi(() -> {
            QObject o = live();
            QMetaMethod m = MetaInfo.find(o.metaObject(), method, given.length,
                    QMetaMethod.MethodType.Slot, QMetaMethod.MethodType.Method, QMetaMethod.MethodType.Signal);
            if (m == null) {
                throw new IllegalArgumentException("no method '" + method + "' with " + given.length + " argument(s) on " + className);
            }
            return Values.toJava(objects, m.invoke(o, Values.toQt(m, given)));
        });
    }

    @Override
    public CompletableFuture<Object> property(String name) {
        return objects.onUi(() -> {
            QObject o = live();
            QMetaProperty p = metaProperty(o, name);
            Object value = p != null ? p.read(o) : o.property(name);
            return Values.toJava(objects, value);
        });
    }

    @Override
    public CompletableFuture<Boolean> setProperty(String name, Object value) {
        return objects.onUi(() -> {
            QObject o = live();
            QMetaProperty p = metaProperty(o, name);
            if (p != null) {
                Object v = Values.toQt(classOf(p), value);
                return p.write(o, v);
            }
            return o.setProperty(name, Values.toQt(null, value));
        });
    }

    private static QMetaProperty metaProperty(QObject o, String name) {
        QMetaProperty p = o.metaObject().property(name);
        return p != null && p.isValid() ? p : null;
    }

    private static Class<?> classOf(QMetaProperty p) {
        try {
            return p.classType();
        } catch (RuntimeException | LinkageError e) {
            return null;
        }
    }

    @Override
    public Subscription on(String signal, SignalHandler handler) {
        Signals.Link[] link = new Signals.Link[1];
        Element element = shuttingDown -> {
            if (link[0] != null) {
                link[0].disconnect();
            }
        };
        objects.onUi(() -> {
            link[0] = Signals.connect(objects, live(), signal, handler);
            objects.addElement(element);
            return null;
        }).exceptionally(t -> {
            objects.owner.logger.warn("Cannot watch {}.{}: {}", className, signal, rootMessage(t));
            return null;
        });
        return () -> objects.onUi(() -> {
            objects.forget(element);
            element.dispose(false);
            return null;
        });
    }

    static String rootMessage(Throwable t) {
        while (t.getCause() != null && t.getCause() != t) {
            t = t.getCause();
        }
        return t.getMessage() != null ? t.getMessage() : t.toString();
    }

    @Override
    public CompletableFuture<List<ClientObject>> children() {
        return objects.onUi(() -> {
            List<ClientObject> out = new ArrayList<>();
            for (QObject c : live().children()) {
                if (c != null) {
                    out.add(objects.wrap(c));
                }
            }
            return out;
        });
    }

    @Override
    public CompletableFuture<Optional<ClientObject>> parent() {
        return objects.onUi(() -> Optional.<ClientObject>ofNullable(objects.wrap(live().parent())));
    }

    @Override
    public void highlight() {
        objects.onUi(() -> {
            if (live() instanceof QWidget w && w.isVisible()) {
                QPoint origin = w.mapToGlobal(new QPoint(0, 0));
                QRubberBand band = new QRubberBand(QRubberBand.Shape.Rectangle, null);
                band.setGeometry(new QRect(origin.x(), origin.y(), Math.max(w.width(), 4), Math.max(w.height(), 4)));
                band.show();
                band.raise();
                QtThread.later(1500, band, band::dispose);
            }
            return null;
        });
    }

    @Override
    public boolean equals(Object o) {
        return o instanceof QtClientObject other && other.qobject == qobject;
    }

    @Override
    public int hashCode() {
        return System.identityHashCode(qobject);
    }

    @Override
    public String toString() {
        return objectName.isEmpty() ? className : className + " \"" + objectName + '"';
    }
}
