package com.github.ozanaaslan.ts3jbridge.qt;

import com.github.ozanaaslan.ts3jbridge.api.event.Subscription;
import com.github.ozanaaslan.ts3jbridge.api.ui.ConnectRequest;
import io.qt.core.QEvent;
import io.qt.core.QMetaObject;
import io.qt.core.QObject;
import io.qt.core.Qt;
import io.qt.gui.QKeyEvent;
import io.qt.gui.QMouseEvent;
import io.qt.gui.QWindow;
import io.qt.widgets.QAbstractButton;
import io.qt.widgets.QApplication;
import io.qt.widgets.QDialog;
import io.qt.widgets.QLineEdit;
import io.qt.widgets.QMainWindow;
import io.qt.widgets.QWidget;
import java.util.Locale;
import java.util.function.Consumer;

/**
 * Takes addresses with a scheme of a module out of TeamSpeak's connect dialog. The client makes a new dialog each time,
 * as a child of the main window; its buttons and the Enter key are watched, so the client never sees such an address.
 */
final class ConnectDialogs implements QtUiProvider.Element {

    private static final String[] BUTTONS = {"connectButton", "connectNewTabButton"};

    private final QtUiProvider.Owner owner;
    private final String scheme;
    private final Consumer<ConnectRequest> handler;
    private QMainWindow main;   // UI thread, like the rest
    private Watcher watcher;
    private QMetaObject.Connection focus;
    private QDialog dialog;
    private boolean disposed;

    private ConnectDialogs(QtUiProvider.Owner owner, String scheme, Consumer<ConnectRequest> handler) {
        this.owner = owner;
        this.scheme = scheme.toLowerCase(Locale.ROOT) + "://";
        this.handler = handler;
    }

    static Subscription watch(QtUiProvider provider, QtUiProvider.Owner owner, String scheme, Consumer<ConnectRequest> handler) {
        ConnectDialogs c = new ConnectDialogs(owner, scheme, handler);
        provider.submit(owner, c::start);
        return () -> provider.submit(owner, m -> {
            owner.elements.remove(c);
            c.dispose(false);
        });
    }

    private void start(QMainWindow m) {
        main = m;
        watcher = new Watcher();
        m.installEventFilter(watcher);
        focus = QApplication.instance() instanceof QApplication app ? app.focusWindowChanged.connect(Slots.<QWindow>accept(w -> look())) : null;
        owner.elements.add(this);
        look();
    }

    private void look() {
        if (disposed || dialog != null && QtUiProvider.alive(dialog)) {
            return;
        }
        for (QWidget w : QApplication.topLevelWidgets()) {
            if (w instanceof QDialog d && (d.objectName().equals("connectDialog") || d.metaObject().className().equals("ConnectDialog")) && address(d) != null) {
                dialog = d;
                d.installEventFilter(watcher);
                for (String name : BUTTONS) {
                    QAbstractButton b = d.findChild(QAbstractButton.class, name);
                    if (b != null) {
                        b.installEventFilter(watcher);
                    }
                }
                return;
            }
        }
    }

    private static QLineEdit address(QDialog d) {
        return d.findChild(QLineEdit.class, "ipLineEdit");
    }

    private static String text(QDialog d, String name) {
        QLineEdit e = d.findChild(QLineEdit.class, name);
        return e == null ? "" : e.text();
    }

    private boolean ours() {
        return address(dialog).text().strip().toLowerCase(Locale.ROOT).startsWith(scheme);
    }

    private void take(boolean newTab) {
        QDialog d = dialog;
        ConnectRequest request = new ConnectRequest(address(d).text().strip().substring(scheme.length()), text(d, "nickLineEdit").strip(),
                text(d, "serverPasswordLineEdit"), text(d, "tokenLineEdit").strip(), newTab);
        QtThread.later(0, d, d::reject);
        QtUiProvider.call(owner, () -> handler.accept(request));
    }

    private static boolean enter(QEvent event) {
        return event instanceof QKeyEvent k && (k.key() == Qt.Key.Key_Return.value() || k.key() == Qt.Key.Key_Enter.value());
    }

    private final class Watcher extends QObject {
        @Override
        public boolean eventFilter(QObject watched, QEvent event) {
            if (disposed || owner.removed || event == null) {
                return false;
            }
            QEvent.Type type = event.type();
            if (watched == main) {
                if (type == QEvent.Type.ChildAdded) {
                    QtThread.later(0, main, ConnectDialogs.this::look); // it is not complete yet
                }
                return false;
            }
            if (dialog == null || !QtUiProvider.alive(dialog)) {
                return false;
            }
            try {
                if (watched == dialog) {
                    if (type == QEvent.Type.KeyPress && enter(event) && ours()) {
                        take(false);
                        return true;
                    }
                    return false;
                }
                if (watched instanceof QAbstractButton b && b.isEnabled() && ours()) {
                    boolean newTab = b.objectName().equals(BUTTONS[1]);
                    if (type == QEvent.Type.MouseButtonRelease && event instanceof QMouseEvent m && m.button() == Qt.MouseButton.LeftButton) {
                        b.setDown(false);
                        if (b.rect().contains(m.pos())) {
                            take(newTab);
                        }
                        return true;
                    }
                    if (type == QEvent.Type.Shortcut || type == QEvent.Type.KeyPress && (enter(event) || ((QKeyEvent) event).key() == Qt.Key.Key_Space.value())) {
                        take(newTab);
                        return true;
                    }
                }
            } catch (RuntimeException e) {
                owner.logger.error("The connect dialog", e);
            }
            return false;
        }
    }

    @Override
    public void dispose(boolean shuttingDown) {
        if (disposed) {
            return;
        }
        disposed = true;
        if (watcher == null) {
            return;
        }
        if (focus != null) {
            QObject.disconnect(focus);
        }
        if (QtUiProvider.alive(main)) {
            main.removeEventFilter(watcher);
        }
        if (dialog != null && QtUiProvider.alive(dialog)) {
            dialog.removeEventFilter(watcher);
            for (String name : BUTTONS) {
                QAbstractButton b = dialog.findChild(QAbstractButton.class, name);
                if (b != null) {
                    b.removeEventFilter(watcher);
                }
            }
        }
        watcher.dispose();
    }
}
