package com.github.ozanaaslan.ts3jbridge.api.module;

import java.util.List;

/** Parsed contents of a module's {@code module.json}. */
public interface ModuleDescriptor {

    /** Unique ID: lowercase letters, digits, '.', '-' and '_'. */
    String id();

    String name();

    String version();

    String description();

    List<String> authors();

    /** Fully qualified name of the class extending {@link Module}. */
    String mainClass();

    /** Modules that must be present and are enabled before this one. */
    List<String> depends();

    /** Modules that are enabled before this one if present. */
    List<String> softDepends();
}
