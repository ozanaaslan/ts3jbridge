package dev.tsjava.runtime.module;

import dev.tsjava.api.module.Module;
import dev.tsjava.api.module.ModuleDescriptor;
import dev.tsjava.api.module.ModuleInfo;
import dev.tsjava.api.module.ModuleState;
import dev.tsjava.runtime.event.OwnedEventBus;
import java.nio.file.Path;
import java.util.Optional;

/** Runtime bookkeeping for one module jar. */
final class ModuleEntry implements ModuleInfo {

    final ModuleDescriptorImpl descriptor;
    final Path file;
    volatile ModuleState state = ModuleState.DISCOVERED;
    volatile String failure;
    volatile Module instance;
    ModuleClassLoader loader;
    OwnedEventBus events;
    TimersImpl timers;
    volatile SettingsImpl settings;

    ModuleEntry(ModuleDescriptorImpl descriptor, Path file) {
        this.descriptor = descriptor;
        this.file = file;
    }

    void fail(String reason) {
        state = ModuleState.FAILED;
        failure = reason;
    }

    @Override
    public ModuleDescriptor descriptor() {
        return descriptor;
    }

    @Override
    public ModuleState state() {
        return state;
    }

    @Override
    public Path file() {
        return file;
    }

    @Override
    public Optional<String> failure() {
        return Optional.ofNullable(failure);
    }

    @Override
    public Optional<Module> instance() {
        return Optional.ofNullable(instance);
    }
}
