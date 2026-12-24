package com.github.ozanaaslan.ts3jbridge.runtime.ui;

import com.github.ozanaaslan.ts3jbridge.api.event.Subscription;
import com.github.ozanaaslan.ts3jbridge.api.log.Logger;
import com.github.ozanaaslan.ts3jbridge.api.ui.ClientAction;
import com.github.ozanaaslan.ts3jbridge.api.ui.DockArea;
import com.github.ozanaaslan.ts3jbridge.api.ui.MenuRef;
import com.github.ozanaaslan.ts3jbridge.api.ui.Panel;
import com.github.ozanaaslan.ts3jbridge.api.ui.Placement;
import com.github.ozanaaslan.ts3jbridge.api.ui.QtCallback;
import com.github.ozanaaslan.ts3jbridge.api.ui.Section;
import com.github.ozanaaslan.ts3jbridge.api.ui.Ui;
import com.github.ozanaaslan.ts3jbridge.api.ui.UiAction;
import java.awt.EventQueue;
import java.awt.event.WindowAdapter;
import java.awt.event.WindowEvent;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.Supplier;
import javax.swing.JComponent;
import javax.swing.JFrame;
import javax.swing.WindowConstants;

/**
 * Fallback used when the client's Qt UI cannot be reached: windows and docks
 * become ordinary Swing frames, menu and section calls do nothing.
 */
public final class SwingUiProvider implements UiProvider {

    private final String reason;
    private final Map<String, List<SwingPanel>> panels = new ConcurrentHashMap<>();
    private final Map<String, Boolean> warned = new ConcurrentHashMap<>();

    public SwingUiProvider(String reason) {
        this.reason = reason;
    }

    @Override
    public Ui forOwner(String owner, Logger logger) {
        return new SwingUi(owner, logger);
    }

    /** A Swing frame for {@code owner}; also used by the Qt layer when it fails. */
    public Panel frame(String owner, String title, int width, int height, Supplier<? extends JComponent> content) {
        SwingPanel p = new SwingPanel(owner, title, width, height, content);
        panels.computeIfAbsent(owner, k -> new CopyOnWriteArrayList<>()).add(p);
        return p;
    }

    @Override
    public void removeOwner(String owner) {
        List<SwingPanel> list = panels.remove(owner);
        if (list != null) {
            list.forEach(SwingPanel::remove);
        }
    }

    @Override
    public void shutdown() {
        List.copyOf(panels.keySet()).forEach(this::removeOwner);
    }

    @Override
    public boolean isAvailable() {
        return false;
    }

    @Override
    public String describe() {
        return "Swing windows only (" + reason + ")";
    }

    /** Logs once per owner that {@code what} is unavailable. */
    public void warnUnavailable(String owner, Logger logger, String what) {
        warnOnce(owner, logger, what);
    }

    private void warnOnce(String owner, Logger logger, String what) {
        if (warned.putIfAbsent(owner + "|" + what, Boolean.TRUE) == null) {
            logger.warn("{} is not available: the TeamSpeak UI could not be reached ({})", what, reason);
        }
    }

    /** The address, if it is one of the web. */
    public static String webAddress(String address) {
        if (!address.matches("(?i)https?://[^\\s\\p{Cntrl}]+")) {
            throw new IllegalArgumentException("not a web address");
        }
        return address;
    }

    private final class SwingUi implements Ui {
        private final String owner;
        private final Logger logger;

        SwingUi(String owner, Logger logger) {
            this.owner = owner;
            this.logger = logger;
        }

        @Override
        public boolean isAvailable() {
            return false;
        }

        @Override
        public MenuRef menu(String... path) {
            warnOnce(owner, logger, "Menus");
            return NoOp.MENU;
        }

        @Override
        public MenuRef addMenu(String title) {
            warnOnce(owner, logger, "Menus");
            return NoOp.MENU;
        }

        @Override
        public com.github.ozanaaslan.ts3jbridge.api.ui.ServerPage serverPage(String title) {
            warnOnce(owner, logger, "Tabs next to the servers");
            return NoOp.SERVER_PAGE;
        }

        @Override
        public MenuRef speakerMenu() {
            warnOnce(owner, logger, "The speaker menu");
            return NoOp.MENU;
        }

        @Override
        public com.github.ozanaaslan.ts3jbridge.api.ui.Bubble bubble(com.github.ozanaaslan.ts3jbridge.api.client.Client client) {
            warnOnce(owner, logger, "Text next to clients");
            return NoOp.BUBBLE;
        }

        @Override
        public com.github.ozanaaslan.ts3jbridge.api.ui.Badge badge(com.github.ozanaaslan.ts3jbridge.api.client.Client client) {
            warnOnce(owner, logger, "Symbols next to clients");
            return NoOp.BADGE;
        }

        @Override
        public MenuRef microphoneMenu() {
            warnOnce(owner, logger, "The microphone menu");
            return NoOp.MENU;
        }

        @Override
        public UiAction addToolBarButton(String text, String toolTip, Runnable onClick) {
            warnOnce(owner, logger, "Toolbar buttons");
            return NoOp.ACTION;
        }

        @Override
        public Panel dock(String title, DockArea area, Supplier<? extends JComponent> content) {
            return frame(owner, title, 360, 480, content);
        }

        @Override
        public com.github.ozanaaslan.ts3jbridge.api.ui.ChatArea chat() {
            warnOnce(owner, logger, "The chat");
            return NoOp.CHAT;
        }

        @Override
        public void browse(String address) {
            String url = webAddress(address);
            try {
                java.awt.Desktop.getDesktop().browse(java.net.URI.create(url));
            } catch (java.io.IOException | RuntimeException e) {
                logger.warn("No browser could be opened: {}", e.toString());
            }
        }

        @Override
        public boolean hasBrowser() {
            return false;
        }

        @Override
        public com.github.ozanaaslan.ts3jbridge.api.ui.WebPanel webDock(String title, DockArea area, java.nio.file.Path page) {
            throw new UnsupportedOperationException("The browser of TeamSpeak is not available here");
        }

        @Override
        public Panel window(String title, int width, int height, Supplier<? extends JComponent> content) {
            return frame(owner, title, width, height, content);
        }

        @Override
        public Panel embed(Section section, Placement placement, Supplier<? extends JComponent> content) {
            warnOnce(owner, logger, "Placing panels inside the TeamSpeak window");
            return NoOp.PANEL;
        }

        @Override
        public ClientAction clientAction(String... menuPath) {
            warnOnce(owner, logger, "Client actions");
            return NoOp.CLIENT_ACTION;
        }

        @Override
        public com.github.ozanaaslan.ts3jbridge.api.ui.ClientObjects objects() {
            return NoOp.OBJECTS;
        }

        @Override
        public void withQt(QtCallback callback) {
            warnOnce(owner, logger, "Qt access");
        }

        @Override
        public CompletableFuture<String> describe() {
            return CompletableFuture.completedFuture("TeamSpeak UI not available: " + reason);
        }

        @Override
        public Subscription onConnect(String scheme, java.util.function.Consumer<com.github.ozanaaslan.ts3jbridge.api.ui.ConnectRequest> handler) {
            return () -> {};
        }

        @Override
        public Subscription onLink(String scheme, java.util.function.Consumer<com.github.ozanaaslan.ts3jbridge.api.ui.LinkClick> handler) {
            return () -> {};
        }

        @Override
        public Subscription whenReady(Runnable action) {
            return () -> {};
        }
    }

    private final class SwingPanel implements Panel {
        private final String owner;
        private final Supplier<? extends JComponent> content;
        private volatile JFrame frame;
        private volatile Runnable onClosed;
        private volatile boolean removed;

        SwingPanel(String owner, String title, int width, int height, Supplier<? extends JComponent> content) {
            this.owner = owner;
            this.content = content;
            EventQueue.invokeLater(() -> {
                if (removed) {
                    return;
                }
                JFrame f = new JFrame(title);
                f.setDefaultCloseOperation(WindowConstants.HIDE_ON_CLOSE);
                f.setContentPane(content.get());
                f.setSize(width, height);
                f.setLocationByPlatform(true);
                f.addWindowListener(new WindowAdapter() {
                    @Override
                    public void windowClosing(WindowEvent e) {
                        Runnable r = onClosed;
                        if (r != null) {
                            r.run();
                        }
                    }
                });
                f.setVisible(true);
                frame = f;
            });
        }

        private void onFrame(java.util.function.Consumer<JFrame> action) {
            EventQueue.invokeLater(() -> {
                JFrame f = frame;
                if (f != null && !removed) {
                    action.accept(f);
                }
            });
        }

        @Override
        public Panel setTitle(String title) {
            onFrame(f -> f.setTitle(title));
            return this;
        }

        @Override
        public Panel setVisible(boolean visible) {
            onFrame(f -> f.setVisible(visible));
            return this;
        }

        @Override
        public Panel show() {
            onFrame(f -> {
                f.setVisible(true);
                f.setState(java.awt.Frame.NORMAL);
                f.toFront();
            });
            return this;
        }

        @Override
        public Panel reload() {
            onFrame(f -> {
                f.setContentPane(content.get());
                f.revalidate();
                f.repaint();
            });
            return this;
        }

        @Override
        public Panel onClosed(Runnable action) {
            onClosed = action;
            return this;
        }

        @Override
        public void remove() {
            removed = true;
            List<SwingPanel> list = panels.get(owner);
            if (list != null) {
                list.remove(this);
            }
            EventQueue.invokeLater(() -> {
                JFrame f = frame;
                frame = null;
                if (f != null) {
                    f.dispose();
                }
            });
        }
    }
}
