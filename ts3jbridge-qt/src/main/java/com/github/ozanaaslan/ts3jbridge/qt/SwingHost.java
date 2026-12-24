package com.github.ozanaaslan.ts3jbridge.qt;

import com.github.ozanaaslan.ts3jbridge.api.log.Logger;
import io.qt.core.QEvent;
import io.qt.core.QSize;
import io.qt.core.Qt;
import io.qt.widgets.QWidget;
import java.awt.BorderLayout;
import java.awt.Dimension;
import java.awt.Dialog;
import java.awt.EventQueue;
import java.awt.Frame;
import java.lang.reflect.Constructor;
import javax.swing.JComponent;
import javax.swing.JLabel;
import javax.swing.JRootPane;
import javax.swing.SwingConstants;
import javax.swing.Timer;

/**
 * A native Qt widget whose window handle parents an AWT embedded frame
 * holding the Swing content. Qt owns position, size and visibility; the
 * frame follows. Qt state is touched on the UI thread, Swing state on the
 * Swing thread.
 */
final class SwingHost extends QWidget {

    private final java.util.function.Supplier<? extends JComponent> content;
    private final Logger logger;

    // Swing thread
    private JComponent component;
    private Frame frame;

    private volatile long attachedHandle;
    private volatile int qtWidth;
    private volatile int qtHeight;
    private volatile double qtRatio = 1.0;
    private volatile int hintWidth;
    private volatile int hintHeight;
    private volatile boolean released;
    private int attachFailures; // Swing thread
    private final Timer settle = new Timer(120, e -> settled());

    SwingHost(QWidget parent, java.util.function.Supplier<? extends JComponent> content, Logger logger, int hintWidth, int hintHeight) {
        super(parent);
        this.content = content;
        this.logger = logger;
        this.hintWidth = hintWidth;
        this.hintHeight = hintHeight;
        settle.setRepeats(false);
        setAttribute(Qt.WidgetAttribute.WA_DontCreateNativeAncestors, true); // leave TeamSpeak's widgets alone
        setAttribute(Qt.WidgetAttribute.WA_NativeWindow, true);
        setAttribute(Qt.WidgetAttribute.WA_OpaquePaintEvent, true);
        destroyed.connect(Slots.run(() -> release(null)));
    }

    @Override
    public QSize sizeHint() {
        return new QSize(hintWidth, hintHeight);
    }

    @Override
    public QSize minimumSizeHint() {
        return new QSize(Math.min(hintWidth, 60), Math.min(hintHeight, 20));
    }

    // One override for all the events the host follows.
    @Override
    public boolean event(QEvent event) {
        boolean result = super.event(event);
        QEvent.Type type = event.type();
        if (type == QEvent.Type.Show) {
            attach();
        } else if (type == QEvent.Type.WinIdChange && isVisible()) {
            attach(); // e.g. a dock was floated: the native window was recreated
        } else if (type == QEvent.Type.Resize) {
            qtWidth = width();
            qtHeight = height();
            qtRatio = devicePixelRatioF();
            EventQueue.invokeLater(this::layoutFrame);
        }
        return result;
    }

    /** UI thread: (re)creates the embedded frame on the current native window. */
    private void attach() {
        if (released) {
            return;
        }
        long handle = winId();
        if (handle == 0 || handle == attachedHandle) {
            return;
        }
        attachedHandle = handle;
        qtWidth = width();
        qtHeight = height();
        qtRatio = devicePixelRatioF();
        EventQueue.invokeLater(() -> {
            if (released || attachedHandle != handle) {
                return;
            }
            if (component == null) {
                component = create();
            }
            Frame old = frame;
            if (old != null) {
                old.removeAll();
                old.dispose();
            }
            try {
                Frame f = Embedding.create(handle);
                f.setLayout(new BorderLayout());
                // With a root pane Swing draws into a buffer first. Without one, every change of size shows an empty panel.
                JRootPane root = new JRootPane();
                root.getContentPane().setLayout(new BorderLayout());
                root.getContentPane().add(component, BorderLayout.CENTER);
                f.setBackground(root.getContentPane().getBackground());
                f.add(root, BorderLayout.CENTER);
                frame = f;
                layoutFrame();
                f.setVisible(true);
                updateHint(f);
            } catch (Throwable t) {
                frame = null;
                if (++attachFailures <= 5) {
                    // The native window can be replaced while Qt settles (tab switch, re-layout): try again shortly.
                    logger.debug("Embedding failed (attempt {}), retrying: {}", attachFailures, t.toString());
                    attachedHandle = 0;
                    int delay = 150 * attachFailures;
                    QtThread.later(delay, this, this::attach);
                } else {
                    logger.error("Could not embed Swing content", t);
                }
            }
        });
    }

    /** UI thread: new content in a new frame. Works also if embedding was given up before. */
    void reload() {
        if (released) {
            return;
        }
        EventQueue.invokeLater(() -> {
            component = null;
            attachFailures = 0;
        });
        attachedHandle = 0;
        if (isVisible()) {
            attach(); // otherwise when it is shown
        }
    }

    private JComponent create() {
        try {
            JComponent c = content.get();
            if (c != null) {
                return c;
            }
            throw new IllegalStateException("content supplier returned null");
        } catch (Throwable t) {
            logger.error("Creating Swing content failed", t);
            return new JLabel("<html><center>This panel failed to load:<br>" + t + "</center></html>", SwingConstants.CENTER);
        }
    }

    /** Swing thread: fits the frame to the Qt widget (device pixels match on both sides). */
    private void layoutFrame() {
        Frame f = frame;
        if (f == null || released) {
            return;
        }
        double awtScale = awtScale(f);
        int w = (int) Math.round(qtWidth * qtRatio / awtScale);
        int h = (int) Math.round(qtHeight * qtRatio / awtScale);
        if (f.getWidth() != w || f.getHeight() != h || f.getX() != 0 || f.getY() != 0) {
            f.setBounds(0, 0, Math.max(w, 1), Math.max(h, 1));
            f.validate();
            settle.restart();
        }
    }

    /** Swing thread: the size has not changed for a moment. Draws everything once more, whatever got lost on the way. */
    private void settled() {
        Frame f = frame;
        if (f != null && !released) {
            f.validate();
            f.repaint();
        }
    }

    /** Swing thread: report the content's preferred size to Qt layouts (toolbar, status bar, docks). */
    private void updateHint(Frame f) {
        Dimension pref = component.getPreferredSize();
        double factor = awtScale(f) / Math.max(qtRatio, 0.01);
        int w = (int) Math.ceil(pref.width * factor);
        int h = (int) Math.ceil(pref.height * factor);
        if (w > 0 && h > 0 && (w != hintWidth || h != hintHeight)) {
            hintWidth = w;
            hintHeight = h;
            QtThread.post(this, this::updateGeometry);
        }
    }

    private static double awtScale(Frame f) {
        try {
            return f.getGraphicsConfiguration().getDefaultTransform().getScaleX();
        } catch (RuntimeException e) {
            return 1.0;
        }
    }

    /**
     * Disposes the Swing side. {@code thenOnUi} runs on the UI thread afterwards (null: nothing).
     * Called on the UI thread, or from the destroyed signal.
     */
    void release(Runnable thenOnUi) {
        if (released) {
            if (thenOnUi != null) {
                thenOnUi.run();
            }
            return;
        }
        released = true;
        EventQueue.invokeLater(() -> {
            Frame f = frame;
            frame = null;
            component = null;
            if (f != null) {
                f.removeAll();
                f.dispose();
            }
            if (thenOnUi != null) {
                QtThread.post(null, thenOnUi);
            }
        });
    }

    /** UI thread, during shutdown: disposes the Swing side now (pumping Qt events while waiting). */
    void releaseNow() {
        if (released) {
            return;
        }
        released = true;
        QtUiProvider.runOnSwingAndPump(() -> {
            Frame f = frame;
            frame = null;
            component = null;
            if (f != null) {
                f.removeAll();
                f.dispose();
            }
        }, 2000);
    }

    /** Creates AWT frames that live inside a foreign native window. */
    static final class Embedding {
        private static final String CLASS = switch (os()) {
            case "win" -> "sun.awt.windows.WEmbeddedFrame";
            case "linux" -> "sun.awt.X11.XEmbeddedFrame";
            default -> null;
        };

        private Embedding() {}

        private static String os() {
            String name = System.getProperty("os.name", "").toLowerCase(java.util.Locale.ROOT);
            return name.startsWith("win") ? "win" : name.contains("mac") ? "mac" : "linux";
        }

        /** Whether Swing can be placed inside TeamSpeak windows here (Windows, Linux/X11; not macOS). */
        static boolean supported() {
            if (CLASS == null || java.awt.GraphicsEnvironment.isHeadless()) {
                return false;
            }
            String pkg = CLASS.substring(0, CLASS.lastIndexOf('.'));
            return Frame.class.getModule().isExported(pkg, Embedding.class.getModule());
        }

        static Frame create(long handle) throws ReflectiveOperationException {
            Constructor<?> ctor = Class.forName(CLASS).getConstructor(long.class);
            Frame f = (Frame) ctor.newInstance(handle);
            // Java cannot block a frame it does not own: every modal dialog would end in a NullPointerException.
            f.setModalExclusionType(Dialog.ModalExclusionType.APPLICATION_EXCLUDE);
            return f;
        }
    }
}
