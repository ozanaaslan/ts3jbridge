package com.github.ozanaaslan.ts3jbridge.qt;

import com.github.ozanaaslan.ts3jbridge.api.event.Subscription;
import com.github.ozanaaslan.ts3jbridge.api.ui.ClassInfo;
import com.github.ozanaaslan.ts3jbridge.api.ui.ClientObject;
import com.github.ozanaaslan.ts3jbridge.api.ui.EventInterceptor;
import com.github.ozanaaslan.ts3jbridge.api.ui.ItemRow;
import com.github.ozanaaslan.ts3jbridge.api.ui.SignalHandler;
import com.github.ozanaaslan.ts3jbridge.qt.QtUiProvider.Element;
import io.qt.core.QMetaMethod;
import io.qt.core.QMetaProperty;
import io.qt.core.QModelIndex;
import io.qt.core.QObject;
import io.qt.core.QPoint;
import io.qt.core.QRect;
import io.qt.widgets.QAbstractItemView;
import io.qt.widgets.QAction;
import io.qt.widgets.QRubberBand;
import io.qt.widgets.QWidget;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.Callable;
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
    QObject live() {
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
            return Values.toJava(objects, read(live(), name));
        });
    }

    static Object read(QObject o, String name) {
        QMetaProperty p = metaProperty(o, name);
        return p != null ? p.read(o) : o.property(name);
    }

    @Override
    public CompletableFuture<Boolean> setProperty(String name, Object value) {
        return objects.onUi(() -> write(name, value));
    }

    /** UI thread. */
    boolean write(String name, Object value) {
        QObject o = live();
        QMetaProperty p = metaProperty(o, name);
        if (p != null) {
            return p.write(o, Values.toQt(classOf(p), value));
        }
        o.setProperty(name, Values.toQt(null, value)); // Qt answers false for every dynamic property
        return true;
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
        return link("watch", signal, () -> Signals.connect(objects, live(), signal, handler));
    }

    @Override
    public Subscription intercept(String eventType, EventInterceptor handler) {
        return link("intercept", eventType, () -> Interceptor.install(objects, live(), eventType, handler));
    }

    @Override
    public Subscription change(String property, Object value) {
        return link("change", property, () -> Changes.apply(this, property, value));
    }

    @Override
    public CompletableFuture<List<ItemRow>> items() {
        return objects.onUi(() -> Items.read(live()));
    }

    @Override
    public CompletableFuture<Boolean> selectItem(boolean activate, String... path) {
        return objects.onUi(() -> {
            if (!(live() instanceof QAbstractItemView view)) {
                throw new IllegalArgumentException(className + " shows no list, table or tree");
            }
            QModelIndex index = Items.find(Items.model(view), path);
            if (index == null) {
                return false;
            }
            view.setCurrentIndex(index);
            view.scrollTo(index);
            if (activate) {
                QRect r = view.visualRect(index);
                later(() -> Input.mouse(view.viewport(), r.center(), true));
            }
            return true;
        });
    }

    @Override
    public CompletableFuture<Void> click() {
        return input(() -> Input.click(live()));
    }

    @Override
    public CompletableFuture<Void> type(String text) {
        return input(() -> Input.type(live(), text));
    }

    @Override
    public CompletableFuture<Void> press(String key) {
        return input(() -> Input.press(live(), key));
    }

    /**
     * Runs input as its own UI event. A click may open a modal dialog and only return when that is
     * closed, so the future completes as soon as the input has started.
     */
    private CompletableFuture<Void> input(Runnable action) {
        return objects.onUi(() -> {
            if (!(live() instanceof QWidget) && !(qobject instanceof QAction)) {
                throw new IllegalArgumentException(className + " is not something on screen");
            }
            later(action);
            return null;
        });
    }

    private void later(Runnable action) {
        QtThread.post(qobject, () -> {
            try {
                action.run();
            } catch (RuntimeException e) {
                objects.owner.logger.warn("Input to {} failed: {}", this, rootMessage(e));
            }
        });
    }

    private Subscription link(String verb, String what, Callable<Signals.Link> connect) {
        Signals.Link[] link = new Signals.Link[1];
        Element element = shuttingDown -> {
            if (link[0] != null) {
                link[0].disconnect();
            }
        };
        objects.onUi(() -> {
            link[0] = connect.call();
            objects.addElement(element);
            return null;
        }).exceptionally(t -> {
            objects.owner.logger.warn("Cannot {} {}.{}: {}", verb, className, what, rootMessage(t));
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
