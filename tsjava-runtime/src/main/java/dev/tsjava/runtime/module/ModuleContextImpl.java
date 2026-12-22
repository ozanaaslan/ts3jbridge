package dev.tsjava.runtime.module;

import dev.tsjava.api.TeamSpeak;
import dev.tsjava.api.event.EventBus;
import dev.tsjava.api.log.Logger;
import dev.tsjava.api.module.ModuleContext;
import dev.tsjava.api.module.ModuleDescriptor;
import dev.tsjava.api.module.ModuleRegistry;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;

record ModuleContextImpl(ModuleDescriptor descriptor, Logger logger, EventBus events, TeamSpeak teamSpeak, Path configRoot,
                         ModuleRegistry modules, dev.tsjava.api.ui.Ui ui, dev.tsjava.api.hook.Hooks hooks,
                         dev.tsjava.api.audio.Audio audio, dev.tsjava.api.widget.Widgets widgets,
                         dev.tsjava.api.command.Commands commands, dev.tsjava.api.peer.Peers peers,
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
