package com.github.ozanaaslan.ts3jbridge.runtime.module;

import com.github.ozanaaslan.ts3jbridge.api.module.Module;
import com.github.ozanaaslan.ts3jbridge.api.module.ModuleDescriptor;
import com.github.ozanaaslan.ts3jbridge.api.module.ModuleInfo;
import com.github.ozanaaslan.ts3jbridge.api.module.ModuleState;
import com.github.ozanaaslan.ts3jbridge.runtime.event.OwnedEventBus;
import java.nio.file.Path;
import java.util.Optional;

/** Runtime bookkeeping for one module jar. */
final class ModuleEntry implements ModuleInfo {

    final ModuleDescriptorImpl descriptor;
    final Path file;
    volatile ModuleState state = ModuleState.DISCOVERED;
    volatile String failure;
    volatile Module instance;
    volatile ModuleClassLoader loader;
    volatile long enabledAt; // nanoTime
    volatile long startMillis;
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
