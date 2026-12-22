package dev.tsjava.api.module;

import dev.tsjava.api.TeamSpeak;
import dev.tsjava.api.event.EventBus;
import dev.tsjava.api.log.Logger;
import java.nio.file.Path;
import java.util.Objects;

/**
 * Base class of a TSJava module. The class named as {@code main} in the
 * module's {@code module.json} must extend it and have a public no-arg
 * constructor.
 *
 * <p>Lifecycle: {@link #onLoad()} for every module (in dependency order),
 * then {@link #onEnable()}, and {@link #onDisable()} in reverse order when
 * the module is unloaded, reloaded or TeamSpeak shuts down.
 */
public abstract class Module {

    private ModuleContext context;

    /** Called by the runtime before {@link #onLoad()}; not for module code. */
    public final void initialize(ModuleContext context) {
        if (this.context != null) {
            throw new IllegalStateException("Module already initialized");
        }
        this.context = Objects.requireNonNull(context);
    }

    /** Early setup that must happen before any module is enabled. */
    public void onLoad() throws Exception {}

    /** Register listeners, start work. */
    public void onEnable() throws Exception {}

    /** Stop work. Listeners and subscriptions are removed automatically afterwards. */
    public void onDisable() throws Exception {}

    public final ModuleContext context() {
        if (context == null) {
            throw new IllegalStateException("Module not initialized yet (do not use the context in the constructor)");
        }
        return context;
    }

    public final ModuleDescriptor descriptor() {
        return context().descriptor();
    }

    public final Logger logger() {
        return context().logger();
    }

    public final EventBus events() {
        return context().events();
    }

    public final TeamSpeak teamSpeak() {
        return context().teamSpeak();
    }

    public final dev.tsjava.api.ui.Ui ui() {
        return context().ui();
    }

    public final dev.tsjava.api.hook.Hooks hooks() {
        return context().hooks();
    }

    public final dev.tsjava.api.audio.Audio audio() {
        return context().audio();
    }

    public final dev.tsjava.api.widget.Widgets widgets() {
        return context().widgets();
    }

    public final Path dataFolder() {
        return context().dataFolder();
    }
}
