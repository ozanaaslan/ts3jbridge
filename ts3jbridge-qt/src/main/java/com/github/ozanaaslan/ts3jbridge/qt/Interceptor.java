package com.github.ozanaaslan.ts3jbridge.qt;

import com.github.ozanaaslan.ts3jbridge.api.ui.EventInterceptor;
import com.github.ozanaaslan.ts3jbridge.api.ui.InterceptedEvent;
import io.qt.core.QEvent;
import io.qt.core.QObject;
import io.qt.core.QPoint;
import io.qt.gui.QKeyEvent;
import io.qt.gui.QKeySequence;
import io.qt.gui.QMouseEvent;
import io.qt.widgets.QLineEdit;

/** A Qt event filter on one object, handing one type of event to a module before the object gets it. UI thread. */
final class Interceptor extends QObject {

    private final QtObjects objects;
    private final QtClientObject target;
    private final QEvent.Type type;
    private final EventInterceptor handler;
    private boolean active = true;

    private Interceptor(QtObjects objects, QtClientObject target, QEvent.Type type, EventInterceptor handler) {
        this.objects = objects;
        this.target = target;
        this.type = type;
        this.handler = handler;
    }

    static Signals.Link install(QtObjects objects, QObject o, String eventType, EventInterceptor handler) {
        Interceptor filter = new Interceptor(objects, objects.wrap(o), type(eventType), handler);
        o.installEventFilter(filter);
        return () -> {
            if (filter.active) {
                filter.active = false;
                if (!o.isDisposed()) {
                    o.removeEventFilter(filter);
                }
                filter.disposeLater();
            }
        };
    }

    static QEvent.Type type(String name) {
        for (QEvent.Type t : QEvent.Type.values()) {
            if (t.name().equalsIgnoreCase(name)) {
                return t;
            }
        }
        throw new IllegalArgumentException("unknown event type '" + name + "' (see QEvent::Type, e.g. MouseButtonPress, KeyPress, Close, Show)");
    }

    @Override
    public boolean eventFilter(QObject watched, QEvent event) {
        if (!active || objects.owner.removed || event == null || event.type() != type) {
            return false;
        }
        try {
            int x = 0;
            int y = 0;
            String button = "";
            String key = "";
            String text = "";
            if (event instanceof QMouseEvent m) {
                QPoint p = m.pos();
                x = p.x();
                y = p.y();
                button = m.button().name();
            } else if (event instanceof QKeyEvent k && !isPassword(watched)) {
                key = new QKeySequence(k.key() | k.modifiers().value()).toString();
                text = k.text();
            }
            InterceptedEvent e = new InterceptedEvent(target, type.name(), x, y, button, key, text);
            handler.intercept(e);
            if (e.isCancelled()) {
                event.ignore(); // a window whose close event is ignored stays open
                return true;
            }
        } catch (Throwable t) {
            objects.owner.logger.error("Interceptor for {} on {} failed", type.name(), target, t);
        }
        return false;
    }

    private static boolean isPassword(QObject o) {
        return o instanceof QLineEdit line && line.echoMode() != QLineEdit.EchoMode.Normal;
    }
}
