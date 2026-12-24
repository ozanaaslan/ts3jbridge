package com.github.ozanaaslan.ts3jbridge.qt;

import io.qt.core.QCoreApplication;
import io.qt.core.QEvent;
import io.qt.core.QObject;
import io.qt.core.QPoint;
import io.qt.core.QPointF;
import io.qt.core.Qt;
import io.qt.gui.QKeyEvent;
import io.qt.gui.QKeySequence;
import io.qt.gui.QMouseEvent;
import io.qt.widgets.QAbstractButton;
import io.qt.widgets.QAction;
import io.qt.widgets.QWidget;

/** Uses an element of the client like a person would, without moving the real mouse or needing the focus. UI thread. */
final class Input {

    private static final int MODIFIER_MASK = 0xFE000000;

    private Input() {}

    static void click(QObject o) {
        if (o instanceof QAction a) {
            a.trigger();
        } else if (o instanceof QAbstractButton b) {
            b.click();
        } else {
            QWidget w = widget(o);
            mouse(w, new QPoint(w.width() / 2, w.height() / 2), false);
        }
    }

    static void mouse(QWidget w, QPoint at, boolean twice) {
        send(w, QEvent.Type.MouseButtonPress, at);
        send(w, QEvent.Type.MouseButtonRelease, at);
        if (twice && !w.isDisposed()) {
            send(w, QEvent.Type.MouseButtonDblClick, at);
            send(w, QEvent.Type.MouseButtonRelease, at);
        }
    }

    private static void send(QWidget w, QEvent.Type type, QPoint at) {
        if (w.isDisposed()) {
            return; // the click closed the window
        }
        Qt.MouseButtons held = new Qt.MouseButtons(type == QEvent.Type.MouseButtonRelease ? Qt.MouseButton.NoButton : Qt.MouseButton.LeftButton);
        QPointF local = new QPointF(at);
        QPointF global = new QPointF(w.mapToGlobal(at));
        QCoreApplication.sendEvent(w, new QMouseEvent(type, local, global, Qt.MouseButton.LeftButton, held, new Qt.KeyboardModifiers(0)));
    }

    static void type(QObject o, String text) {
        QWidget w = widget(o);
        text.codePoints().forEach(c -> key(w, 0, 0, Character.toString(c)));
    }

    static void press(QObject o, String key) {
        QKeySequence sequence = QKeySequence.fromString(key, QKeySequence.SequenceFormat.PortableText);
        if (sequence.count() != 1 || (sequence.at(0) & ~MODIFIER_MASK) == Qt.Key.Key_unknown.value()) {
            throw new IllegalArgumentException("unknown key '" + key + "' (e.g. Return, Escape, Ctrl+A)");
        }
        int combined = sequence.at(0);
        key(widget(o), combined & ~MODIFIER_MASK, combined & MODIFIER_MASK, "");
    }

    private static void key(QWidget w, int code, int modifiers, String text) {
        for (QEvent.Type type : new QEvent.Type[] {QEvent.Type.KeyPress, QEvent.Type.KeyRelease}) {
            if (!w.isDisposed()) {
                QCoreApplication.sendEvent(w, new QKeyEvent(type, code, new Qt.KeyboardModifiers(modifiers), text));
            }
        }
    }

    static QWidget widget(QObject o) {
        if (o instanceof QWidget w) {
            if (!w.isEnabled()) {
                throw new IllegalStateException(w.metaObject().className() + " is disabled");
            }
            return w;
        }
        throw new IllegalArgumentException(o.metaObject().className() + " is not something on screen");
    }
}
