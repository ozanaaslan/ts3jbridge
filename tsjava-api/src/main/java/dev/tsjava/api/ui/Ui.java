package dev.tsjava.api.ui;

import dev.tsjava.api.event.Subscription;
import java.util.concurrent.CompletableFuture;
import java.util.function.Supplier;
import javax.swing.JComponent;

/**
 * The TeamSpeak client's own user interface: menus, toolbar, docks, windows
 * and the existing sections of the main window.
 *
 * <p><b>Threading.</b> Every method may be called from any thread and returns
 * immediately; the change is applied on TeamSpeak's UI thread shortly after.
 * Swing content is created and updated on the Swing event thread
 * ({@code Supplier}s passed here run there). Never block the Swing thread
 * waiting for TeamSpeak's UI thread.
 *
 * <p><b>Ownership.</b> Everything a module adds is removed when the module is
 * disabled or reloaded; call {@code remove()} on a handle to remove it earlier.
 *
 * <p><b>Availability.</b> Hooking into the client needs the Qt layer
 * ({@link #isAvailable()}). Without it, {@link #window} and {@link #dock}
 * fall back to ordinary Swing windows and menu calls do nothing.
 */
public interface Ui {

    /** Whether the client's UI could be reached (the Qt layer is loaded). */
    boolean isAvailable();

    /** An existing menu of the menu bar, by visible title without '&' (case-insensitive), e.g. {@code menu("Tools")}; nested: {@code menu("Bookmarks", "Sub")}. */
    MenuRef menu(String... path);

    /** The client's "Plugins" menu. */
    default MenuRef pluginsMenu() {
        return menu("Plugins");
    }

    /** A new top-level menu in the menu bar, owned by the module. */
    MenuRef addMenu(String title);

    /** Adds a button to the main toolbar (next to Away, Mute, ...). */
    UiAction addToolBarButton(String text, String toolTip, Runnable onClick);

    /** Adds a dockable panel with Swing content to the main window. The user can move, float and close it. */
    Panel dock(String title, DockArea area, Supplier<? extends JComponent> content);

    /** A tool window owned by the TeamSpeak main window (stays above it, closes with it). */
    Panel window(String title, int width, int height, Supplier<? extends JComponent> content);

    /**
     * Places Swing content inside an existing part of the main window. For
     * sections that exist once per server tab ({@link Section#perServerTab()}),
     * the supplier is called once for every server tab, including tabs opened later.
     */
    Panel embed(Section section, Placement placement, Supplier<? extends JComponent> content);

    /** A built-in client action by menu path, e.g. {@code clientAction("Connections", "Disconnect from Current")}. */
    ClientAction clientAction(String... menuPath);

    /**
     * The client's live objects: signals, slots and properties by name, beyond the plugin SDK.
     * Without the Qt layer every lookup finds nothing.
     */
    ClientObjects objects();

    /** Runs code with direct QtJambi access on TeamSpeak's UI thread (for anything this API does not cover). */
    void withQt(QtCallback callback);

    /** A readable outline of the main window's widgets (class, objectName, size), for finding things with {@link #withQt}. */
    CompletableFuture<String> describe();

    /** Runs when the client UI has been found (immediately if it already was). */
    Subscription whenReady(Runnable action);
}
