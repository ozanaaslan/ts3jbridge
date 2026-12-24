package com.github.ozanaaslan.ts3jbridge.qt;

import com.github.ozanaaslan.ts3jbridge.api.log.Logger;
import com.github.ozanaaslan.ts3jbridge.api.ui.Panel;
import com.github.ozanaaslan.ts3jbridge.api.ui.WebPanel;
import io.qt.core.QDir;
import io.qt.core.QMimeData;
import io.qt.core.QUrl;
import io.qt.gui.QImage;
import io.qt.widgets.QStackedWidget;
import io.qt.widgets.QTabWidget;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;
import java.util.function.Predicate;

/** A web page exactly over the pages of a tab widget. */
final class WebCover implements WebPanel {

    private final Consumer<Runnable> ui; // runs it on TeamSpeak's thread, unless the tabs are gone
    private volatile Consumer<String> handler = t -> {};
    private QStackedWidget pages;
    private WebView view;

    WebCover(Consumer<Runnable> ui) {
        this.ui = ui;
    }

    /** UI thread. @param later runs what comes from the page */
    void start(QTabWidget tabs, QStackedWidget over, Path file, Consumer<Runnable> later, Logger logger, Predicate<QMimeData> drops) {
        pages = over;
        view = new WebView(tabs, file, text -> later.accept(() -> handler.accept(text)), logger);
        view.hide();
        view.takeFiles(drops);
        fit();
    }

    /** The files in it, or its picture as a new file. */
    static List<Path> files(QMimeData data, Logger logger) {
        List<Path> files = new ArrayList<>();
        if (data == null) {
            return files;
        }
        for (QUrl url : data.urls()) {
            if (url.isLocalFile()) {
                files.add(Path.of(QDir.toNativeSeparators(url.toLocalFile())));
            }
        }
        if (files.isEmpty() && data.hasImage() && !data.hasText() && data.imageData() instanceof QImage picture && !picture.isNull()) {
            try {
                Path file = Files.createTempFile("picture-", ".png");
                if (picture.save(file.toString(), "PNG")) {
                    files.add(file);
                }
            } catch (IOException e) {
                logger.warn("Cannot take the picture from the clipboard: {}", e.toString());
            }
        }
        return files;
    }

    private void on(Runnable action) {
        ui.accept(() -> {
            if (QtUiProvider.alive(view)) {
                action.run();
            }
        });
    }

    void fit() {
        if (QtUiProvider.alive(view) && QtUiProvider.alive(pages)) {
            view.setGeometry(pages.geometry());
        }
    }

    void raise() {
        if (QtUiProvider.alive(view) && view.isVisible()) {
            view.raise();
        }
    }

    void end() {
        if (QtUiProvider.alive(view)) {
            view.hide();
            view.end();
        }
        view = null;
    }

    @Override
    public WebPanel send(String text) {
        on(() -> view.post(text));
        return this;
    }

    @Override
    public WebPanel onMessage(Consumer<String> value) {
        handler = value;
        return this;
    }

    @Override
    public Panel setTitle(String title) {
        return this; // it has none
    }

    @Override
    public Panel setVisible(boolean visible) {
        on(() -> {
            view.setVisible(visible);
            fit();
            raise();
        });
        return this;
    }

    @Override
    public Panel show() {
        return setVisible(true);
    }

    @Override
    public Panel reload() {
        on(() -> view.again());
        return this;
    }

    @Override
    public Panel onClosed(Runnable action) {
        return this; // the user cannot close it
    }

    @Override
    public void remove() {
        on(this::end);
    }
}
