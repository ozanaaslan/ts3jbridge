package com.github.ozanaaslan.ts3jbridge.api.module;

import com.github.ozanaaslan.ts3jbridge.api.TeamSpeak;
import com.github.ozanaaslan.ts3jbridge.api.event.EventBus;
import com.github.ozanaaslan.ts3jbridge.api.log.Logger;
import java.nio.file.Path;

/** Everything the runtime provides to one module. */
public interface ModuleContext {

    ModuleDescriptor descriptor();

    Logger logger();

    /** Event bus view owned by this module. */
    EventBus events();

    TeamSpeak teamSpeak();

    /** Per-module folder for configuration and data ({@code ts3jbridge/config/<module id>}), created on first access. */
    Path dataFolder();

    /** Information about the other installed modules. */
    ModuleRegistry modules();

    /** The TeamSpeak client's user interface (menus, docks, windows, sections). */
    com.github.ozanaaslan.ts3jbridge.api.ui.Ui ui();

    /** Right-click menus, hotkeys and the info panel. */
    com.github.ozanaaslan.ts3jbridge.api.hook.Hooks hooks();

    /** Voice effects, sounds and 3D positions. */
    com.github.ozanaaslan.ts3jbridge.api.audio.Audio audio();

    /** Small panels in the info area of the TeamSpeak window. */
    com.github.ozanaaslan.ts3jbridge.api.widget.Widgets widgets();

    /** Chat commands. */
    com.github.ozanaaslan.ts3jbridge.api.command.Commands commands();

    /** Messages to the same module in other people's clients. */
    com.github.ozanaaslan.ts3jbridge.api.peer.Peers peers();

    /** Options on the module's page in the module manager. */
    com.github.ozanaaslan.ts3jbridge.api.settings.Settings settings();

    /** Values that survive a restart. */
    com.github.ozanaaslan.ts3jbridge.api.store.Store store();

    /** Later and repeated actions. */
    com.github.ozanaaslan.ts3jbridge.api.time.Timers timers();
}
