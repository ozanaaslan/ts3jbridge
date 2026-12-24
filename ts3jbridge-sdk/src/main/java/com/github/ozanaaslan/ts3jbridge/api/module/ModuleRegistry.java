package com.github.ozanaaslan.ts3jbridge.api.module;

import java.util.List;
import java.util.Optional;

public interface ModuleRegistry {

    List<? extends ModuleInfo> all();

    Optional<? extends ModuleInfo> find(String id);

    /** The loaded instance of a module, cast to its main class. */
    default <T extends Module> Optional<T> instance(String id, Class<T> type) {
        return find(id).flatMap(ModuleInfo::instance).filter(type::isInstance).map(type::cast);
    }
}
