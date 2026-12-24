package com.github.ozanaaslan.ts3jbridge.api.module;

import java.nio.file.Path;
import java.util.Optional;

/** Read-only view of an installed module. */
public interface ModuleInfo {

    ModuleDescriptor descriptor();

    ModuleState state();

    Path file();

    /** Why the module is in state {@link ModuleState#FAILED}. */
    Optional<String> failure();

    /** The module instance, if it is loaded. Useful to talk to a dependency directly. */
    Optional<Module> instance();
}
