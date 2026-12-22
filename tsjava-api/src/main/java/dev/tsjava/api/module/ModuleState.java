package dev.tsjava.api.module;

public enum ModuleState {
    /** Found, not loaded yet. */
    DISCOVERED,
    LOADED,
    ENABLED,
    DISABLED,
    /** Loading or enabling failed; see {@link ModuleInfo#failure()}. */
    FAILED
}
