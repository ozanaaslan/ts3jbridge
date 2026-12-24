package com.github.ozanaaslan.ts3jbridge.runtime.module;

import com.github.ozanaaslan.ts3jbridge.api.TeamSpeak;
import com.github.ozanaaslan.ts3jbridge.api.event.EventBus;
import com.github.ozanaaslan.ts3jbridge.api.log.Logger;
import com.github.ozanaaslan.ts3jbridge.api.module.ModuleContext;
import com.github.ozanaaslan.ts3jbridge.api.module.ModuleDescriptor;
import com.github.ozanaaslan.ts3jbridge.api.module.ModuleRegistry;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;

record ModuleContextImpl(ModuleDescriptor descriptor, Logger logger, EventBus events, TeamSpeak teamSpeak, Path configRoot,
                         ModuleRegistry modules, com.github.ozanaaslan.ts3jbridge.api.ui.Ui ui, com.github.ozanaaslan.ts3jbridge.api.hook.Hooks hooks,
                         com.github.ozanaaslan.ts3jbridge.api.audio.Audio audio, com.github.ozanaaslan.ts3jbridge.api.widget.Widgets widgets,
                         com.github.ozanaaslan.ts3jbridge.api.command.Commands commands, com.github.ozanaaslan.ts3jbridge.api.peer.Peers peers,
                         SettingsImpl settings, JsonStore store, TimersImpl timers) implements ModuleContext {

    @Override
    public Path dataFolder() {
        Path dir = configRoot.resolve(descriptor.id());
        try {
            Files.createDirectories(dir);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        return dir;
    }
}
