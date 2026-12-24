package com.github.ozanaaslan.ts3jbridge.qt;

import com.github.ozanaaslan.ts3jbridge.api.ui.DockArea;
import com.github.ozanaaslan.ts3jbridge.api.ui.Panel;
import com.github.ozanaaslan.ts3jbridge.api.ui.WebPanel;
import io.qt.widgets.QMainWindow;
import java.awt.EventQueue;
import java.nio.file.Path;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.function.Consumer;

/** {@link WebPanel} in a dock. */
final class WebDock implements WebPanel, QtUiProvider.Element {

    private final QtUiProvider provider;
    private final QtUiProvider.Owner owner;
    private final Path page;
    private final ExecutorService messages;
    private volatile String title;
    private volatile Runnable onClosed;
    private volatile Consumer<String> handler = t -> {};

    // UI thread
    private PanelDock dock;
    private WebView view;
    private boolean disposed;

    WebDock(QtUiProvider provider, QtUiProvider.Owner owner, String title, Path page) {
        this.provider = provider;
        this.owner = owner;
        this.title = title;
        this.page = page;
        this.messages = Executors.newSingleThreadExecutor(r -> {
            Thread t = new Thread(r, "ts3jbridge-page-" + owner.id);
            t.setDaemon(true);
            return t;
        });
    }

    void create(QMainWindow main, DockArea area) {
        if (disposed || owner.removed) {
            return;
        }
        dock = new PanelDock(title, main, () -> {
            Runnable r = onClosed;
            if (r != null && !disposed) {
                EventQueue.invokeLater(() -> QtUiProvider.call(owner, r));
            }
        });
        dock.setObjectName("ts3jbridge:" + owner.id + ":" + page.getFileName() + ":dock");
        view = new WebView(dock, page, text -> {
            if (!disposed) {
                messages.execute(() -> QtUiProvider.call(owner, () -> handler.accept(text)));
            }
        }, owner.logger);
        dock.setWidget(view);
        main.addDockWidget(QtUi.area(area), dock);
        dock.show();
        owner.elements.add(this);
    }

    private void onUi(Runnable action) {
        provider.submit(owner, main -> {
            if (!disposed && QtUiProvider.alive(dock)) {
                action.run();
            }
        });
    }

    @Override
    public WebPanel send(String text) {
        onUi(() -> view.post(text));
        return this;
    }

    @Override
    public WebPanel onMessage(Consumer<String> value) {
        handler = value;
        return this;
    }

    @Override
    public Panel setTitle(String value) {
        title = value;
        onUi(() -> dock.setWindowTitle(value));
        return this;
    }

    @Override
    public Panel setVisible(boolean visible) {
        onUi(() -> dock.setVisibleQuietly(visible));
        return this;
    }

    @Override
    public Panel show() {
        onUi(() -> {
            dock.show();
            dock.raise();
            dock.activateWindow();
        });
        return this;
    }

    @Override
    public Panel reload() {
        onUi(() -> view.again());
        return this;
    }

    @Override
    public Panel onClosed(Runnable action) {
        onClosed = action;
        return this;
    }

    @Override
    public void remove() {
        provider.submit(owner, main -> {
            owner.elements.remove(this);
            dispose(false);
        });
    }

    @Override
    public void dispose(boolean shuttingDown) {
        if (disposed) {
            return;
        }
        disposed = true;
        messages.shutdown();
        if (QtUiProvider.alive(dock)) {
            dock.hide();
            if (dock.parentWidget() instanceof QMainWindow main) {
                main.removeDockWidget(dock);
            }
            if (QtUiProvider.alive(view)) {
                view.end();
            }
            dock.dispose();
        }
    }
}
