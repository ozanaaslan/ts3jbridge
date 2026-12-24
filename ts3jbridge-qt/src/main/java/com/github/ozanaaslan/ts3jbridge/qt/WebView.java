package com.github.ozanaaslan.ts3jbridge.qt;

import com.github.ozanaaslan.ts3jbridge.api.log.Logger;
import io.qt.core.QMimeData;
import io.qt.core.QSize;
import io.qt.core.QUrl;
import io.qt.gui.QDragEnterEvent;
import io.qt.gui.QDragMoveEvent;
import io.qt.gui.QDropEvent;
import io.qt.webengine.core.QWebEngineUrlRequestInfo;
import io.qt.webengine.core.QWebEngineUrlRequestInterceptor;
import io.qt.webengine.widgets.QWebEngineDownloadItem;
import io.qt.webengine.widgets.QWebEnginePage;
import io.qt.webengine.widgets.QWebEngineProfile;
import io.qt.webengine.widgets.QWebEngineScript;
import io.qt.webengine.widgets.QWebEngineSettings;
import io.qt.webengine.widgets.QWebEngineView;
import io.qt.widgets.QWidget;
import java.nio.file.Path;
import java.util.ArrayDeque;
import java.util.Queue;
import java.util.function.Consumer;
import java.util.function.Predicate;

/** The client's browser with one local page that cannot leave its files. Only on the UI thread. */
final class WebView extends QWebEngineView {

    private static final String MARK = "\u0001ts3jbridge:";
    private static final String BRIDGE = """
            window.ts3jbridge = (function () {
              var waiting = [], handler = null, log = console.log.bind(console);
              return {
                send: function (text) { log("\\u0001ts3jbridge:" + text); },
                get onMessage() { return handler; },
                set onMessage(f) { handler = f; while (handler && waiting.length) handler(waiting.shift()); },
                got: function (text) { if (handler) handler(text); else waiting.push(text); }
              };
            })();
            """;
    /** The browser of TeamSpeak for Linux crashes at every postMessage, and React works with it. */
    private static final String LINUX = """
            (function () {
              function later(target, data, more) {
                setTimeout(function () {
                  var e = new MessageEvent("message", Object.assign({ data: data }, more));
                  target.dispatchEvent(e);
                }, 0);
              }
              class Port extends EventTarget {
                constructor() { super(); this.other = null; this.handler = null; this.closed = false; }
                get onmessage() { return this.handler; }
                set onmessage(f) {
                  if (this.handler) this.removeEventListener("message", this.handler);
                  this.handler = typeof f === "function" ? f : null;
                  if (this.handler) this.addEventListener("message", this.handler);
                }
                postMessage(data) { if (!this.closed && !this.other.closed) later(this.other, data); }
                start() { }
                close() { this.closed = true; }
              }
              window.MessagePort = Port;
              window.MessageChannel = class MessageChannel {
                constructor() {
                  this.port1 = new Port();
                  this.port2 = new Port();
                  this.port1.other = this.port2;
                  this.port2.other = this.port1;
                }
              };
              window.postMessage = function (data) { later(window, data, { origin: location.origin, source: window }); };
            })();
            """;

    private final Logger logger;
    private final QWebEngineProfile profile;
    private final Page page;
    private final Interceptor interceptor = new Interceptor();
    private final Queue<String> waiting = new ArrayDeque<>();
    private boolean ready;
    private int crashes;
    private Predicate<QMimeData> files;

    WebView(QWidget parent, Path file, Consumer<String> messages, Logger logger) {
        super(parent);
        this.logger = logger;
        profile = new QWebEngineProfile(); // without a name: keeps nothing, and is not the client's own
        profile.setUrlRequestInterceptor(interceptor);
        profile.downloadRequested.connect(Slots.<QWebEngineDownloadItem>accept(item -> {
            item.accept();
            logger.info("Saved {}", Path.of(item.downloadDirectory(), item.downloadFileName()));
        }));
        QWebEngineScript bridge = new QWebEngineScript();
        bridge.setInjectionPoint(QWebEngineScript.InjectionPoint.DocumentCreation);
        bridge.setWorldId(QWebEngineScript.ScriptWorldId.MainWorld.value());
        bridge.setSourceCode(System.getProperty("os.name").startsWith("Linux") ? LINUX + BRIDGE : BRIDGE);
        page = new Page(profile, messages);
        page.scripts().insert(bridge); // not in the profile: from there it is missing after a crash
        page.settings().setAttribute(QWebEngineSettings.WebAttribute.LocalContentCanAccessRemoteUrls, false);
        page.settings().setAttribute(QWebEngineSettings.WebAttribute.JavascriptCanAccessClipboard, true);
        page.settings().setAttribute(QWebEngineSettings.WebAttribute.PluginsEnabled, false);
        setPage(page);
        setContextMenuPolicy(io.qt.core.Qt.ContextMenuPolicy.NoContextMenu);
        page.loadFinished.connect(Slots.<Boolean>accept(ok -> {
            if (ok) {
                ready = true;
            } else if (!ready) { // otherwise it was only a blocked link
                logger.warn("Could not load {}", file);
            }
            while (ready && !waiting.isEmpty()) {
                post(waiting.remove());
            }
        }));
        page.renderProcessTerminated.connect(Slots.run(() -> {
            ready = false;
            if (++crashes <= 3) {
                logger.warn("The page crashed, loading it again");
                QtThread.later(500, this, () -> page.triggerAction(QWebEnginePage.WebAction.Reload));
            } else {
                logger.error("The page crashed too often");
            }
        }));
        page.load(QUrl.fromLocalFile(file.toAbsolutePath().toString()));
    }

    @Override
    public QSize sizeHint() {
        return new QSize(560, 480);
    }

    /** Files dropped here go to the handler and not to the page. */
    void takeFiles(Predicate<QMimeData> handler) {
        files = handler;
    }

    @Override
    protected void dragEnterEvent(QDragEnterEvent e) {
        if (files == null) {
            super.dragEnterEvent(e);
        } else if (e.mimeData().hasUrls()) {
            e.acceptProposedAction();
        }
    }

    @Override
    protected void dragMoveEvent(QDragMoveEvent e) {
        if (files == null) {
            super.dragMoveEvent(e);
        } else if (e.mimeData().hasUrls()) {
            e.acceptProposedAction();
        }
    }

    @Override
    protected void dropEvent(QDropEvent e) {
        if (files == null) {
            super.dropEvent(e);
        } else if (files.test(e.mimeData())) {
            e.acceptProposedAction();
        }
    }

    void post(String text) {
        if (ready) {
            page.runJavaScript("ts3jbridge.got(" + quote(text) + ")");
        } else {
            waiting.add(text);
        }
    }

    void again() {
        ready = false;
        crashes = 0;
        page.triggerAction(QWebEnginePage.WebAction.Reload);
    }

    /** The page has to go before its profile. */
    void end() {
        page.dispose();
        profile.dispose();
        interceptor.dispose();
        dispose();
    }

    static String quote(String text) {
        StringBuilder s = new StringBuilder(text.length() + 16).append('"');
        for (int i = 0; i < text.length(); i++) {
            char c = text.charAt(i);
            if (c == '"' || c == '\\') {
                s.append('\\').append(c);
            } else if (c < ' ' || c == '\u2028' || c == '\u2029' || c == '<') {
                s.append(String.format("\\u%04x", (int) c));
            } else {
                s.append(c);
            }
        }
        return s.append('"').toString();
    }

    private final class Page extends QWebEnginePage {
        private final Consumer<String> messages;

        Page(QWebEngineProfile profile, Consumer<String> messages) {
            super(profile);
            this.messages = messages;
        }

        @Override
        protected void javaScriptConsoleMessage(JavaScriptConsoleMessageLevel level, String message, int line, String source) {
            if (message.startsWith(MARK)) {
                messages.accept(message.substring(MARK.length()));
            } else if (level == JavaScriptConsoleMessageLevel.ErrorMessageLevel) {
                logger.warn("Page: {} (line {})", message.length() > 500 ? message.substring(0, 500) : message, line);
            }
        }

        @Override
        protected boolean acceptNavigationRequest(QUrl url, NavigationType type, boolean mainFrame) {
            return mainFrame && url.isLocalFile() && type != NavigationType.NavigationTypeLinkClicked;
        }

        @Override
        protected QWebEnginePage createWindow(WebWindowType type) {
            return null;
        }
    }

    /** Called on the browser's own thread. */
    private static final class Interceptor extends QWebEngineUrlRequestInterceptor {
        @Override
        public void interceptRequest(QWebEngineUrlRequestInfo info) {
            String scheme = info.requestUrl().scheme();
            if (!scheme.equals("file") && !scheme.equals("data") && !scheme.equals("blob")) {
                info.block(true);
            }
        }
    }
}
