package com.github.ozanaaslan.ts3jbridge.api.ui;

import java.awt.Component;
import java.awt.Dialog;
import java.awt.EventQueue;
import java.awt.FileDialog;
import java.awt.Frame;
import java.awt.SecondaryLoop;
import java.awt.Toolkit;
import java.awt.Window;
import java.io.File;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.FutureTask;
import javax.swing.JFileChooser;
import javax.swing.SwingUtilities;
import javax.swing.filechooser.FileNameExtensionFilter;

/**
 * The file dialog of the system: Explorer on Windows, and on Linux the one of the desktop (GNOME, KDE, ...), also from inside a
 * Flatpak. Every method waits for the user. On Swing's thread windows go on being drawn meanwhile.
 *
 * <pre>{@code
 * List<Path> sounds = FilePicker.open(panel, "Add sounds", true, "Sounds", "mp3", "wav");
 * }</pre>
 */
public final class FilePicker {

    /**
     * What is asked for.
     *
     * @param save whether a name for a new file is asked for
     * @param many whether several files may be chosen
     * @param start the folder to begin in, for saving with the suggested name; may be null
     * @param kind what the files are, for example "Sounds"
     * @param endings without dots; empty for all files
     */
    public record Request(String title, boolean save, boolean many, Path start, String kind, List<String> endings) {}

    /** For ts3jbridge itself: the way to the dialog of the system. */
    @FunctionalInterface
    public interface Native {
        /** @return empty if the user cancelled, null if there is no such dialog here */
        List<Path> show(Request request) throws Exception;
    }

    private static volatile Native system = r -> null;

    private FilePicker() {}

    /** For ts3jbridge itself. */
    public static void use(Native way) {
        system = way;
    }

    /**
     * Asks for files to open.
     *
     * @param parent something in the window it belongs to; may be null
     * @param kind what the files are, for example "Sounds"; without endings it does not matter
     * @return empty if the user cancelled
     */
    public static List<Path> open(Component parent, String title, boolean many, String kind, String... endings) {
        return ask(parent, new Request(title, false, many, null, kind, List.of(endings)));
    }

    /** Asks for files of any kind. */
    public static List<Path> open(Component parent, String title, boolean many) {
        return open(parent, title, many, "All files");
    }

    /**
     * Asks where to save a file.
     *
     * @param suggested the folder with a name
     * @return null if the user cancelled
     */
    public static Path save(Component parent, String title, Path suggested) {
        List<Path> chosen = ask(parent, new Request(title, true, false, suggested, "All files", List.of()));
        return chosen.isEmpty() ? null : chosen.get(0);
    }

    private static List<Path> ask(Component parent, Request r) {
        List<Path> chosen;
        try {
            chosen = EventQueue.isDispatchThread() ? pumping(() -> system.show(r)) : system.show(r);
        } catch (Exception e) {
            chosen = null;
        }
        if (chosen != null) {
            return chosen;
        }
        if (EventQueue.isDispatchThread()) {
            return java(parent, r);
        }
        FutureTask<List<Path>> task = new FutureTask<>(() -> java(parent, r));
        EventQueue.invokeLater(task);
        try {
            return task.get();
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return List.of();
        } catch (ExecutionException e) {
            throw new IllegalStateException(e.getCause());
        }
    }

    /** Waits on Swing's thread without stopping it. */
    private static List<Path> pumping(Callable<List<Path>> what) throws Exception {
        SecondaryLoop loop = Toolkit.getDefaultToolkit().getSystemEventQueue().createSecondaryLoop();
        FutureTask<List<Path>> task = new FutureTask<>(what);
        Thread t = new Thread(() -> {
            task.run();
            EventQueue.invokeLater(loop::exit); // not before it was entered
        }, "ts3jbridge-file-dialog");
        t.setDaemon(true);
        t.start();
        loop.enter();
        return task.get();
    }

    /** With what Java has: also native on Windows. */
    private static List<Path> java(Component parent, Request r) {
        if (System.getProperty("os.name", "").toLowerCase(Locale.ROOT).startsWith("linux")) { // AWT may only have a dialog of the eighties there
            JFileChooser c = new JFileChooser();
            c.setDialogTitle(r.title);
            c.setMultiSelectionEnabled(r.many);
            if (r.start != null) {
                c.setSelectedFile(r.start.toFile());
            }
            if (!r.endings.isEmpty()) {
                c.setFileFilter(new FileNameExtensionFilter(r.kind, r.endings.toArray(String[]::new)));
            }
            if ((r.save ? c.showSaveDialog(parent) : c.showOpenDialog(parent)) != JFileChooser.APPROVE_OPTION) {
                return List.of();
            }
            return Arrays.stream(r.many ? c.getSelectedFiles() : new File[] {c.getSelectedFile()}).map(File::toPath).toList();
        }
        Window w = parent == null ? null : parent instanceof Window own ? own : SwingUtilities.getWindowAncestor(parent);
        int mode = r.save ? FileDialog.SAVE : FileDialog.LOAD;
        FileDialog d = w instanceof Dialog owner ? new FileDialog(owner, r.title, mode) : new FileDialog(w instanceof Frame owner ? owner : null, r.title, mode);
        try {
            d.setMultipleMode(r.many);
            if (r.start != null) {
                d.setDirectory(String.valueOf(r.start.toAbsolutePath().getParent()));
                d.setFile(r.start.getFileName().toString());
            } else if (!r.endings.isEmpty()) {
                d.setFile(String.join(";", r.endings.stream().map(e -> "*." + e).toList()));
            }
            d.setVisible(true);
            return Arrays.stream(d.getFiles()).map(File::toPath).toList();
        } finally {
            d.dispose();
        }
    }
}
