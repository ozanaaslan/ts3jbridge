package com.github.ozanaaslan.ts3jbridge.qt;

import com.github.ozanaaslan.ts3jbridge.api.event.Subscription;
import com.github.ozanaaslan.ts3jbridge.api.ui.LinkClick;
import io.qt.core.QEvent;
import io.qt.core.QMetaObject;
import io.qt.core.QObject;
import io.qt.core.QUrl;
import io.qt.core.Qt;
import io.qt.gui.QBrush;
import io.qt.gui.QColor;
import io.qt.gui.QDesktopServices;
import io.qt.gui.QMouseEvent;
import io.qt.gui.QPalette;
import io.qt.gui.QTextBlock;
import io.qt.gui.QTextCharFormat;
import io.qt.gui.QTextCursor;
import io.qt.widgets.QMainWindow;
import io.qt.widgets.QStackedWidget;
import io.qt.widgets.QTabWidget;
import io.qt.widgets.QTextBrowser;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Links with a scheme of a module in TeamSpeak's own chat. The client leaves such text as it is, so it becomes a link here;
 * a click is taken before the client sees it. Links in other places reach us as those that the client wants to open. UI thread.
 */
final class ChatLinks implements QtUiProvider.Element {

    private static final int MOST = 500; // lines that are looked at in one go
    private static final Pattern PERSON = Pattern.compile("client://\\d+/([^~]+)~.*", Pattern.DOTALL);
    private static final Pattern TIME = Pattern.compile("\\s*([<\\[(][\\d:., /APMapm-]*[>\\])])?\\s*");
    private static final Pattern COLOUR = Pattern.compile("(?:^|[\\s,}])a(?::link)?\\s*\\{[^}]*?(?<![-\\w])color:\\s*(#[0-9a-fA-F]{6})");

    private final QtUiProvider.Owner owner;
    private final String scheme;
    private final Pattern link;
    private final Consumer<LinkClick> handler;
    private final List<Tab> open = new ArrayList<>();
    private QMainWindow main;
    private QStackedWidget pages;
    private Pages watcher;
    private boolean disposed;

    private ChatLinks(QtUiProvider.Owner owner, String scheme, Consumer<LinkClick> handler) {
        if (!scheme.matches("[a-z][a-z0-9]{1,30}") || scheme.matches("https?|file|client|channelid|ts3.*|mailto|ftp")) {
            throw new IllegalArgumentException("Not a scheme of a module: " + scheme);
        }
        this.owner = owner;
        this.scheme = scheme;
        this.link = link(scheme);
        this.handler = handler;
    }

    static Subscription watch(QtUiProvider provider, QtUiProvider.Owner owner, String scheme, Consumer<LinkClick> handler) {
        ChatLinks c = new ChatLinks(owner, scheme, handler);
        provider.submit(owner, c::start);
        return () -> provider.submit(owner, m -> {
            owner.elements.remove(c);
            c.dispose(false);
        });
    }

    static Pattern link(String scheme) {
        return Pattern.compile("(?i)\\b" + scheme + "://[^\\s\\[\\]<>\"]*[^\\s\\[\\]<>\".,;:!?)']");
    }

    /** The unique ID in the link on a name, or empty. */
    static String person(String href) {
        Matcher m = PERSON.matcher(href);
        if (!m.matches()) {
            return "";
        }
        try {
            return URLDecoder.decode(m.group(1).replace("+", "%2B"), StandardCharsets.UTF_8);
        } catch (IllegalArgumentException e) {
            return "";
        }
    }

    /** Whether only the time is before the name, so it is the writer and not somebody who is mentioned. */
    static boolean begins(String before) {
        return TIME.matcher(before).matches();
    }

    private void start(QMainWindow m) {
        main = m;
        owner.elements.add(this);
        QDesktopServices.setUrlHandler(scheme, new Opened());
        QTabWidget tabs = m.findChild(QTabWidget.class, "ChatTabWidget");
        pages = tabs == null ? null : tabs.findChild(QStackedWidget.class, "qt_tabwidget_stackedwidget");
        if (pages == null) {
            return;
        }
        watcher = new Pages();
        pages.installEventFilter(watcher);
        look();
    }

    private void look() {
        if (disposed || !QtUiProvider.alive(pages)) {
            return;
        }
        open.removeIf(t -> !QtUiProvider.alive(t.text));
        for (QTextBrowser b : pages.findChildren(QTextBrowser.class)) {
            if (open.stream().noneMatch(t -> t.text == b)) {
                open.add(new Tab(b));
            }
        }
    }

    private void take(String address, String uid) {
        QtUiProvider.call(owner, () -> handler.accept(new LinkClick(address, uid)));
    }

    private final class Opened implements QDesktopServices.UrlHandler {
        @Override
        public void handleUrl(QUrl url) {
            if (!disposed && !owner.removed) {
                take(url.toString(), "");
            }
        }
    }

    private final class Pages extends QObject {
        @Override
        public boolean eventFilter(QObject watched, QEvent event) {
            if (!disposed && event != null && event.type() == QEvent.Type.ChildAdded) {
                QtThread.later(0, main, ChatLinks.this::look); // it is not complete yet
            }
            return false;
        }
    }

    /** One tab of the chat. */
    private final class Tab extends QObject {
        private final QTextBrowser text;
        private final QMetaObject.Connection changed;
        private String pressed;
        private boolean waiting;
        private int seen; // lines that were looked at

        Tab(QTextBrowser text) {
            this.text = text;
            text.viewport().installEventFilter(this);
            changed = text.textChanged.connect(Slots.run(() -> {
                if (!waiting) {
                    waiting = true;
                    QtThread.later(0, text, this::link);
                }
            }));
            link();
        }

        private void link() {
            waiting = false;
            if (disposed || !QtUiProvider.alive(text)) {
                return;
            }
            int lines = text.document().blockCount();
            // a full chat loses its first line for each new one, so the number alone does not say what is new
            int from = lines > seen ? Math.max(seen - 1, lines - MOST) : lines - 50;
            seen = lines;
            for (QTextBlock b = text.document().findBlockByNumber(Math.max(0, from)); b.isValid(); b = b.next()) {
                String line = b.text();
                Matcher m = link.matcher(line);
                while (m.find()) {
                    QTextCursor c = new QTextCursor(b);
                    c.setPosition(b.position() + m.start() + 1);
                    if (!c.charFormat().isAnchor()) {
                        c.setPosition(b.position() + m.start());
                        c.setPosition(b.position() + m.end(), QTextCursor.MoveMode.KeepAnchor);
                        c.mergeCharFormat(format(m.group()));
                    }
                }
            }
        }

        private QTextCharFormat format(String address) {
            Matcher own = COLOUR.matcher(text.document().defaultStyleSheet());
            QTextCharFormat f = new QTextCharFormat();
            f.setAnchor(true);
            f.setAnchorHref(address);
            f.setFontUnderline(true);
            f.setForeground(new QBrush(own.find() ? new QColor(own.group(1)) : text.palette().color(QPalette.ColorRole.Link)));
            return f;
        }

        /** Who wrote the line here, or one above it if the message has several. */
        private String writer(QMouseEvent at) {
            QTextBlock b = text.cursorForPosition(at.pos()).block();
            for (int back = 0; b.isValid() && back < 100; back++, b = b.previous()) {
                QTextCursor c = new QTextCursor(b);
                for (int i = 1; i <= Math.min(40, b.length() - 1); i++) {
                    c.setPosition(b.position() + i);
                    String href = c.charFormat().isAnchor() ? c.charFormat().anchorHref() : "";
                    if (!href.isEmpty()) {
                        if (!person(href).isEmpty() && begins(b.text().substring(0, i - 1))) {
                            return person(href);
                        }
                        break;
                    }
                }
            }
            return "";
        }

        @Override
        public boolean eventFilter(QObject watched, QEvent event) {
            if (disposed || owner.removed || !(event instanceof QMouseEvent m) || m.button() != Qt.MouseButton.LeftButton) {
                return false;
            }
            try {
                String here = text.anchorAt(m.pos());
                boolean ours = here != null && here.regionMatches(true, 0, scheme + "://", 0, scheme.length() + 3);
                if (event.type() == QEvent.Type.MouseButtonPress || event.type() == QEvent.Type.MouseButtonDblClick) {
                    pressed = ours ? here : null;
                    return ours;
                }
                if (event.type() == QEvent.Type.MouseButtonRelease && pressed != null) {
                    if (pressed.equals(here)) {
                        take(here, writer(m));
                    }
                    pressed = null;
                    return true;
                }
            } catch (RuntimeException e) {
                owner.logger.error("A link in the chat", e);
            }
            return false;
        }

        void end() {
            if (QtUiProvider.alive(text)) {
                QObject.disconnect(changed);
                text.viewport().removeEventFilter(this);
            }
            dispose();
        }
    }

    @Override
    public void dispose(boolean shuttingDown) {
        if (disposed) {
            return;
        }
        disposed = true;
        if (main == null) {
            return;
        }
        QDesktopServices.unsetUrlHandler(scheme);
        if (watcher != null) {
            if (QtUiProvider.alive(pages)) {
                pages.removeEventFilter(watcher);
            }
            watcher.dispose();
        }
        open.forEach(Tab::end);
        open.clear();
    }
}
