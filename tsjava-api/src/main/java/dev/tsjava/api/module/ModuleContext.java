package dev.tsjava.api.module;

import dev.tsjava.api.TeamSpeak;
import dev.tsjava.api.event.EventBus;
import dev.tsjava.api.log.Logger;
import java.nio.file.Path;

/** Everything the runtime provides to one module. */
public interface ModuleContext {

    ModuleDescriptor descriptor();

    Logger logger();

    /** Event bus view owned by this module. */
    EventBus events();

    TeamSpeak teamSpeak();

    /** Per-module folder for configuration and data ({@code tsjava/config/<module id>}), created on first access. */
    Path dataFolder();

    /** Information about the other installed modules. */
    ModuleRegistry modules();

    /** The TeamSpeak client's user interface (menus, docks, windows, sections). */
    dev.tsjava.api.ui.Ui ui();

    /** Right-click menus, hotkeys and the info panel. */
    dev.tsjava.api.hook.Hooks hooks();

    /** Voice effects, sounds and 3D positions. */
    dev.tsjava.api.audio.Audio audio();

    /** Small panels in the info area of the TeamSpeak window. */
    dev.tsjava.api.widget.Widgets widgets();

    /** Chat commands. */
    dev.tsjava.api.command.Commands commands();

    /** Messages to the same module in other people's clients. */
    dev.tsjava.api.peer.Peers peers();

    /** Options on the module's page in the module manager. */
    dev.tsjava.api.settings.Settings settings();

    /** Values that survive a restart. */
    dev.tsjava.api.store.Store store();

    /** Later and repeated actions. */
    dev.tsjava.api.time.Timers timers();
}
