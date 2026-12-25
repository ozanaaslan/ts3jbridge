package com.github.ozanaaslan.ts3jbridge.runtime.module;

import com.github.ozanaaslan.ts3jbridge.api.TeamSpeak;
import com.github.ozanaaslan.ts3jbridge.api.log.Logger;
import com.github.ozanaaslan.ts3jbridge.api.module.Module;
import com.github.ozanaaslan.ts3jbridge.api.module.ModuleInfo;
import com.github.ozanaaslan.ts3jbridge.api.module.ModuleRegistry;
import com.github.ozanaaslan.ts3jbridge.api.module.ModuleState;
import com.github.ozanaaslan.ts3jbridge.api.ui.Ui;
import com.github.ozanaaslan.ts3jbridge.runtime.event.EventBusImpl;
import com.github.ozanaaslan.ts3jbridge.runtime.log.RuntimeLog;
import java.io.IOException;
import java.io.InputStream;
import java.net.URL;
import java.lang.reflect.InvocationTargetException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.jar.JarFile;
import java.util.stream.Stream;
import java.util.zip.ZipEntry;

/**
 * Discovers module jars in {@code ts3jbridge/modules}, orders them by
 * dependencies and drives their lifecycle.
 */
public final class ModuleManager implements ModuleRegistry {

    @FunctionalInterface
    interface LifecycleStep {
        void run(Module module) throws Exception;
    }

    private final Path modulesDir;
    private final Path configDir;
    private final RuntimeLog log;
    private final Logger logger;
    private final EventBusImpl eventBus;
    private final TeamSpeak teamSpeak;
    private final UiHooks ui;
    private final ClassLoader apiLoader = Module.class.getClassLoader();
    private final Path disabledFile;
    private final Path enabledFile;
    private final Set<String> disabledIds = new java.util.TreeSet<>();
    /** Modules the user switched on; only matters for those that do not start by themselves. */
    private final Set<String> enabledIds = new java.util.TreeSet<>();
    private final List<Runnable> changeListeners = new CopyOnWriteArrayList<>();

    /** UI integration: per-module {@link Ui}, cleanup, and the QtJambi loader for modules using raw Qt. */
    public interface UiHooks {
        Ui forModule(String id, Logger logger);

        com.github.ozanaaslan.ts3jbridge.api.hook.Hooks hooks(String id, Logger logger);

        com.github.ozanaaslan.ts3jbridge.api.audio.Audio audio(String id, com.github.ozanaaslan.ts3jbridge.api.event.EventBus events, Logger logger);

        com.github.ozanaaslan.ts3jbridge.api.widget.Widgets widgets(String id, Logger logger);

        void removeOwner(String id);

        ClassLoader qtLoader();
    }

    private final ModuleTrust trust;

    /** In enable order; failed modules at the end. */
    private final List<ModuleEntry> entries = new CopyOnWriteArrayList<>();

    public ModuleManager(Path modulesDir, Path configDir, RuntimeLog log, EventBusImpl eventBus, TeamSpeak teamSpeak, UiHooks ui) {
        this.ui = ui;
        this.modulesDir = modulesDir;
        this.configDir = configDir;
        this.log = log;
        this.logger = log.logger("ts3jbridge:modules");
        this.disabledFile = configDir.resolve("disabled-modules.txt");
        this.enabledFile = configDir.resolve("enabled-modules.txt");
        readIds(disabledFile, disabledIds);
        readIds(enabledFile, enabledIds);
        // Java keeps a jar open once a module has read a file from it by URL (getResource); it could then
        // not be replaced or deleted on Windows.
        java.net.URLConnection.setDefaultUseCaches("jar", false);
        this.eventBus = eventBus;
        this.teamSpeak = teamSpeak;
        this.trust = new ModuleTrust(configDir.resolve("module-files.properties"), logger);
    }

    // ---- lifecycle ------------------------------------------------------

    public synchronized void loadAndEnableAll() {
        List<ModuleEntry> discovered = discover();
        for (ModuleEntry e : discovered) {
            if (e.state == ModuleState.DISCOVERED && isOff(e.descriptor)) {
                e.state = ModuleState.DISABLED;
            }
        }
        List<ModuleEntry> ordered = order(discovered);
        entries.clear();
        entries.addAll(ordered);
        for (ModuleEntry e : discovered) {
            if (!ordered.contains(e)) {
                entries.add(e);
            }
        }
        ordered.forEach(this::load);
        ordered.forEach(this::enable);

        long enabled = entries.stream().filter(e -> e.state == ModuleState.ENABLED).count();
        logger.info("{} of {} module(s) enabled", enabled, entries.size());
        for (ModuleEntry e : entries) {
            if (e.state == ModuleState.FAILED) {
                logger.warn("Module {} ({}) failed: {}", e.descriptor.id(), e.file.getFileName(), e.failure);
            }
        }
        fireChanged();
    }

    public synchronized void disableAll() {
        List<ModuleEntry> reversed = new ArrayList<>(sortByDependencies(entries));
        java.util.Collections.reverse(reversed);
        for (ModuleEntry e : reversed) {
            stop(e, ModuleState.DISABLED, null);
        }
        for (ModuleEntry e : entries) {
            cleanup(e);
        }
        fireChanged();
    }

    /** Disables everything, rescans the modules folder and starts again. */
    public synchronized void reloadAll() {
        disableAll();
        loadAndEnableAll();
    }

    // ---- single-module operations (module manager window, commands) -----

    /** The options of a running module; empty if it has none. */
    public Optional<SettingsImpl> settings(String id) {
        return entries.stream().filter(e -> e.descriptor.id().equals(id)).findFirst().map(e -> e.settings).filter(s -> !s.items().isEmpty());
    }

    /** Called after any change of module states. */
    public void addChangeListener(Runnable listener) {
        changeListeners.add(listener);
    }

    public void removeChangeListener(Runnable listener) {
        changeListeners.remove(listener);
    }

    private void fireChanged() {
        for (Runnable r : changeListeners) {
            try {
                r.run();
            } catch (Throwable t) {
                logger.warn("Module change listener failed", t);
            }
        }
    }

    /** Whether the module is meant to be off: switched off by the user, or not switched on yet if it does not start by itself. */
    public synchronized boolean isDisabled(String id) {
        return disabledIds.contains(id) || find(id).map(m -> isOff(((ModuleEntry) m).descriptor)).orElse(false);
    }

    private boolean isOff(ModuleDescriptorImpl d) {
        return disabledIds.contains(d.id()) || !d.autostart() && !enabledIds.contains(d.id());
    }

    /** Enables a module (and the modules it needs) and clears its "disabled" mark. */
    public synchronized void enable(String id) {
        setDisabled(id, false);
        enableWithDependencies(id, new HashSet<>());
        retryDependents(id);
        fireChanged();
    }

    /** Disables a module, and first the enabled modules that depend on it. Remembered across restarts. */
    public synchronized void disable(String id) {
        ModuleEntry e = entry(id);
        setDisabled(id, true);
        for (ModuleEntry d : enabledDependents(id)) {
            stop(d, ModuleState.FAILED, "Dependency '" + id + "' is disabled");
        }
        stop(e, ModuleState.DISABLED, null);
        fireChanged();
    }

    /** Stops a module and its enabled dependents, re-reads their jars and starts them again. */
    public synchronized void reload(String id) {
        ModuleEntry e = entry(id);
        List<ModuleEntry> dependents = enabledDependents(id);
        for (ModuleEntry d : dependents) {
            stop(d, ModuleState.DISABLED, null);
        }
        stop(e, ModuleState.DISABLED, null);
        if (!isDisabled(id)) {
            enableWithDependencies(id, new HashSet<>());
        }
        java.util.Collections.reverse(dependents);
        for (ModuleEntry d : dependents) {
            enableWithDependencies(d.descriptor.id(), new HashSet<>());
        }
        fireChanged();
    }

    /**
     * Copies a module (jar or script) into the modules folder and enables it. A module with the same id is
     * stopped and replaced. Returns the module id.
     */
    public synchronized String install(Path jar) throws IOException {
        ModuleDescriptorImpl descriptor = readDescriptor(jar);
        String id = descriptor.id();
        ModuleEntry existing = (ModuleEntry) find(id).orElse(null);
        if (existing != null && ModuleDescriptorImpl.isScript(existing.file) != ModuleDescriptorImpl.isScript(jar)) {
            throw new IOException("the module '" + id + "' already exists as " + existing.file.getFileName() + "; remove it first");
        }
        if (existing != null) {
            trust(existing); // its key may not be known yet
        }
        trust.require(id, jar);
        List<ModuleEntry> dependents = existing == null ? List.of() : enabledDependents(id);
        for (ModuleEntry d : dependents) {
            stop(d, ModuleState.DISABLED, null);
        }
        Path target = modulesDir.resolve(jar.getFileName().toString());
        if (existing != null) {
            stop(existing, ModuleState.DISABLED, null);
            target = existing.file;
        } else if (Files.exists(target)) {
            target = modulesDir.resolve(id + (ModuleDescriptorImpl.isScript(jar) ? ".js" : ".jar"));
        }
        if (!jar.toAbsolutePath().normalize().equals(target.toAbsolutePath().normalize())) {
            try {
                replace(jar, target);
            } catch (IOException ex) {
                if (existing != null) { // go on with the old version
                    startAgain(existing, dependents);
                    fireChanged();
                }
                throw ex;
            }
        }
        if (existing == null) {
            entries.add(new ModuleEntry(descriptor, target));
        }
        setDisabled(id, false);
        enableWithDependencies(id, new HashSet<>());
        java.util.Collections.reverse(dependents);
        for (ModuleEntry d : dependents) {
            enableWithDependencies(d.descriptor.id(), new HashSet<>());
        }
        retryDependents(id);
        logger.info("Installed {} from {}", id, jar.getFileName());
        fireChanged();
        return id;
    }

    /** A newer version that was fetched. It stays off if the module is off. */
    synchronized void update(String id, String version, Path jar) throws IOException {
        ModuleDescriptorImpl d = readDescriptor(jar);
        ModuleInfo now = find(id).orElseThrow(() -> new IOException("the module is gone"));
        if (!d.id().equals(id) || !d.version().equals(version) || ModuleUpdates.compare(version, now.descriptor().version()) <= 0) {
            throw new IOException("the file is not version " + version + " of this module");
        }
        if (trust(now).map(r -> r.signature() != ModuleTrust.Signature.SIGNED).orElse(true)) {
            throw new IOException("the installed version is not signed");
        }
        boolean off = now.state() != ModuleState.ENABLED && isDisabled(id);
        install(jar);
        if (off) {
            disable(id);
        }
    }

    private void startAgain(ModuleEntry e, List<ModuleEntry> dependents) {
        if (!isDisabled(e.descriptor.id())) {
            enableWithDependencies(e.descriptor.id(), new HashSet<>());
        }
        for (int i = dependents.size() - 1; i >= 0; i--) {
            enableWithDependencies(dependents.get(i).descriptor.id(), new HashSet<>());
        }
    }

    /** Copies next to the target first, so that a failure never leaves half a file. */
    private static void replace(Path source, Path target) throws IOException {
        Path copy = target.resolveSibling(target.getFileName() + ".new");
        try {
            Files.copy(source, copy, java.nio.file.StandardCopyOption.REPLACE_EXISTING);
            whenReleased(() -> Files.move(copy, target, java.nio.file.StandardCopyOption.REPLACE_EXISTING));
        } finally {
            Files.deleteIfExists(copy);
        }
    }

    @FunctionalInterface
    private interface FileStep {
        void run() throws IOException;
    }

    /** Windows refuses while the file is open. A stopped module may have left streams for the garbage collector. */
    private static void whenReleased(FileStep step) throws IOException {
        for (int attempt = 1; ; attempt++) {
            try {
                step.run();
                return;
            } catch (java.nio.file.FileSystemException ex) {
                if (attempt == 4) {
                    throw ex;
                }
                System.gc();
                try {
                    Thread.sleep(100L * attempt);
                } catch (InterruptedException interrupted) {
                    Thread.currentThread().interrupt();
                    throw ex;
                }
            }
        }
    }

    /** Stops a module and deletes its jar. */
    public synchronized void remove(String id) throws IOException {
        ModuleEntry e = entry(id);
        for (ModuleEntry d : enabledDependents(id)) {
            stop(d, ModuleState.FAILED, "Missing dependency '" + id + "'");
        }
        stop(e, ModuleState.DISABLED, null);
        cleanup(e);
        whenReleased(() -> Files.deleteIfExists(e.file));
        entries.remove(e);
        forget(id);
        trust.forget(id);
        logger.info("Removed {} ({})", id, e.file.getFileName());
        fireChanged();
    }

    /** Picks up jars added to the modules folder since the last scan (without touching running modules). */
    public synchronized List<String> scanForNew() {
        Set<Path> known = new HashSet<>();
        entries.forEach(e -> known.add(e.file.toAbsolutePath().normalize()));
        List<String> added = new ArrayList<>();
        for (ModuleEntry e : discover()) {
            if (known.contains(e.file.toAbsolutePath().normalize()) || find(e.descriptor.id()).isPresent()) {
                continue;
            }
            entries.add(e);
            added.add(e.descriptor.id());
            if (e.state == ModuleState.DISCOVERED && !isDisabled(e.descriptor.id())) {
                enableWithDependencies(e.descriptor.id(), new HashSet<>());
            } else if (e.state == ModuleState.DISCOVERED) {
                e.state = ModuleState.DISABLED;
            }
        }
        if (!added.isEmpty()) {
            fireChanged();
        }
        return added;
    }

    private ModuleEntry entry(String id) {
        return (ModuleEntry) find(id).orElseThrow(() -> new IllegalArgumentException("No module '" + id + "'"));
    }

    /** Re-reads the jar of a stopped module and starts it, after its hard dependencies. */
    private void enableWithDependencies(String id, Set<String> visiting) {
        ModuleEntry e = entry(id);
        if (e.state == ModuleState.ENABLED || !visiting.add(id)) {
            return;
        }
        ModuleEntry fresh = refresh(e);
        if (fresh.state == ModuleState.FAILED) {
            return;
        }
        for (String dep : fresh.descriptor.depends()) {
            if (find(dep).isEmpty()) {
                fresh.fail("Missing dependency '" + dep + "'");
                return;
            }
            if (isDisabled(dep)) {
                fresh.fail("Dependency '" + dep + "' is disabled");
                return;
            }
            enableWithDependencies(dep, visiting);
        }
        load(fresh);
        enable(fresh);
    }

    /** Replaces a stopped entry with a fresh one read from its jar (picks up a changed jar). */
    private ModuleEntry refresh(ModuleEntry e) {
        cleanup(e);
        ModuleEntry fresh;
        try {
            fresh = new ModuleEntry(readDescriptor(e.file), e.file);
        } catch (Exception ex) {
            fresh = new ModuleEntry(e.descriptor, e.file);
            fresh.fail(invalid(e.file, ex));
        }
        int index = entries.indexOf(e);
        if (index >= 0) {
            entries.set(index, fresh);
        } else {
            entries.add(fresh);
        }
        return fresh;
    }

    /** Modules that failed because {@code id} was missing or disabled get another chance. */
    private void retryDependents(String id) {
        for (ModuleEntry d : List.copyOf(entries)) {
            if (d.state == ModuleState.FAILED && d.descriptor.depends().contains(id) && !isDisabled(d.descriptor.id())) {
                enableWithDependencies(d.descriptor.id(), new HashSet<>());
            }
        }
    }

    /** Enabled modules that (transitively) hard-depend on {@code id}, dependents of dependents first. */
    private List<ModuleEntry> enabledDependents(String id) {
        List<ModuleEntry> out = new ArrayList<>();
        Set<String> targets = new HashSet<>(Set.of(id));
        boolean grew;
        do {
            grew = false;
            for (ModuleEntry e : entries) {
                if (e.state == ModuleState.ENABLED && !targets.contains(e.descriptor.id())
                        && e.descriptor.depends().stream().anyMatch(targets::contains)) {
                    targets.add(e.descriptor.id());
                    out.add(e);
                    grew = true;
                }
            }
        } while (grew);
        java.util.Collections.reverse(out);
        return out;
    }

    /** Runs onDisable if enabled, releases everything, and sets the given state. */
    private void stop(ModuleEntry e, ModuleState newState, String reason) {
        if (e.state == ModuleState.ENABLED) {
            try {
                runStep(e, Module::onDisable);
                logger.info("Disabled {}", e.descriptor.id());
            } catch (Throwable t) {
                logger.error("Error while disabling {}", e.descriptor.id(), unwrap(t));
            }
        }
        cleanup(e);
        if (newState == ModuleState.FAILED) {
            e.fail(reason);
        } else {
            e.state = newState;
            e.failure = null;
        }
    }

    private void setDisabled(String id, boolean disabled) {
        if (disabled ? disabledIds.add(id) : disabledIds.remove(id)) {
            writeIds(disabledFile, disabledIds);
        }
        if (disabled ? enabledIds.remove(id) : enabledIds.add(id)) {
            writeIds(enabledFile, enabledIds);
        }
    }

    private void forget(String id) {
        if (disabledIds.remove(id)) {
            writeIds(disabledFile, disabledIds);
        }
        if (enabledIds.remove(id)) {
            writeIds(enabledFile, enabledIds);
        }
    }

    private void writeIds(Path file, Set<String> ids) {
        try {
            Files.createDirectories(file.getParent());
            Files.write(file, ids, StandardCharsets.UTF_8);
        } catch (IOException ex) {
            logger.warn("Could not save {}", file, ex);
        }
    }

    private void readIds(Path file, Set<String> ids) {
        try {
            if (Files.exists(file)) {
                for (String line : Files.readAllLines(file, StandardCharsets.UTF_8)) {
                    if (!line.isBlank()) {
                        ids.add(line.strip());
                    }
                }
            }
        } catch (IOException ex) {
            logger.warn("Could not read {}", file, ex);
        }
    }

    // ---- discovery & ordering ------------------------------------------

    private List<ModuleEntry> discover() {
        List<Path> jars;
        try (Stream<Path> files = Files.list(modulesDir)) {
            jars = files.filter(ModuleManager::isModuleFile).filter(Files::isRegularFile).sorted().toList();
        } catch (IOException e) {
            logger.error("Cannot list {}", modulesDir, e);
            return List.of();
        }

        List<ModuleEntry> result = new ArrayList<>();
        Map<String, ModuleEntry> byId = new HashMap<>();
        for (Path jar : jars) {
            ModuleEntry entry;
            try {
                entry = new ModuleEntry(readDescriptor(jar), jar);
            } catch (Exception e) {
                entry = new ModuleEntry(ModuleDescriptorImpl.broken(jar.getFileName().toString()), jar);
                entry.fail(invalid(jar, e));
            }
            ModuleEntry existing = byId.putIfAbsent(entry.descriptor.id(), entry);
            if (existing != null && entry.state != ModuleState.FAILED) {
                entry.fail("Duplicate module id '" + entry.descriptor.id() + "' (also in " + existing.file.getFileName() + ")");
            }
            result.add(entry);
        }
        return result;
    }

    /** A Java module (.jar) or a script (.js). */
    public static boolean isModuleFile(Path file) {
        return file.getFileName().toString().toLowerCase(java.util.Locale.ROOT).endsWith(".jar") || ModuleDescriptorImpl.isScript(file);
    }

    private static String invalid(Path file, Exception e) {
        return (ModuleDescriptorImpl.isScript(file) ? "Cannot read the script: " : "Invalid " + ModuleDescriptorImpl.FILE_NAME + ": ") + e.getMessage();
    }

    /** The jars a module is loaded from. A script runs on the shared JavaScript layer, in a class loader of its own. */
    private URL[] classPath(ModuleEntry e) throws IOException {
        if (!ModuleDescriptorImpl.isScript(e.file)) {
            return new URL[] {e.file.toUri().toURL()};
        }
        Path js = modulesDir.resolveSibling("lib").resolve("js");
        URL[] urls = new URL[2];
        int i = 0;
        for (String jar : List.of("ts3jbridge-js.jar", "rhino.jar")) {
            if (!Files.isRegularFile(js.resolve(jar))) {
                throw new IOException("JavaScript support is not installed (missing lib/js/" + jar + ")");
            }
            urls[i++] = js.resolve(jar).toUri().toURL();
        }
        return urls;
    }

    private static ModuleDescriptorImpl readDescriptor(Path jar) throws IOException {
        if (ModuleDescriptorImpl.isScript(jar)) {
            return ModuleDescriptorImpl.parseScript(jar.getFileName().toString(), Files.readString(jar));
        }
        try (JarFile file = new JarFile(jar.toFile())) {
            ZipEntry entry = file.getEntry(ModuleDescriptorImpl.FILE_NAME);
            if (entry == null) {
                throw new IOException(ModuleDescriptorImpl.FILE_NAME + " not found in jar");
            }
            try (InputStream in = file.getInputStream(entry)) {
                return ModuleDescriptorImpl.parse(new String(in.readAllBytes(), StandardCharsets.UTF_8));
            }
        }
    }

    /**
     * Dependency order (dependencies first). Modules with missing hard
     * dependencies or in a dependency cycle are marked failed and left out.
     */
    static List<ModuleEntry> order(List<ModuleEntry> discovered) {
        Map<String, ModuleEntry> byId = new LinkedHashMap<>();
        for (ModuleEntry e : discovered) {
            if (e.state != ModuleState.FAILED) {
                byId.put(e.descriptor.id(), e);
            }
        }

        boolean changed;
        do {
            changed = false;
            for (ModuleEntry e : byId.values()) {
                if (e.state == ModuleState.FAILED || e.state == ModuleState.DISABLED) {
                    continue;
                }
                for (String dep : e.descriptor.depends()) {
                    ModuleEntry d = byId.get(dep);
                    if (d == null) {
                        e.fail("Missing dependency '" + dep + "'");
                    } else if (d.state == ModuleState.FAILED) {
                        e.fail("Dependency '" + dep + "' failed");
                    } else if (d.state == ModuleState.DISABLED && e.state != ModuleState.DISABLED) {
                        e.fail("Dependency '" + dep + "' is disabled");
                    } else {
                        continue;
                    }
                    changed = true;
                    break;
                }
            }
        } while (changed);

        List<ModuleEntry> ordered = new ArrayList<>();
        Set<ModuleEntry> done = new HashSet<>();
        List<ModuleEntry> path = new ArrayList<>();
        for (ModuleEntry e : byId.values()) {
            visit(e, byId, done, path, ordered);
        }
        ordered.removeIf(e -> e.state == ModuleState.FAILED || e.state == ModuleState.DISABLED);
        return ordered;
    }

    /** Dependencies first; no state changes. Missing dependencies are ignored, cycles broken arbitrarily. */
    static List<ModuleEntry> sortByDependencies(List<ModuleEntry> entries) {
        Map<String, ModuleEntry> byId = new LinkedHashMap<>();
        entries.forEach(e -> byId.putIfAbsent(e.descriptor.id(), e));
        List<ModuleEntry> out = new ArrayList<>();
        Set<ModuleEntry> seen = new HashSet<>();
        for (ModuleEntry e : byId.values()) {
            sortVisit(e, byId, seen, out);
        }
        return out;
    }

    private static void sortVisit(ModuleEntry e, Map<String, ModuleEntry> byId, Set<ModuleEntry> seen, List<ModuleEntry> out) {
        if (!seen.add(e)) {
            return;
        }
        for (String id : concat(e.descriptor.depends(), e.descriptor.softDepends())) {
            ModuleEntry d = byId.get(id);
            if (d != null) {
                sortVisit(d, byId, seen, out);
            }
        }
        out.add(e);
    }

    private static void visit(ModuleEntry e, Map<String, ModuleEntry> byId, Set<ModuleEntry> done, List<ModuleEntry> path,
                              List<ModuleEntry> ordered) {
        if (done.contains(e) || e.state == ModuleState.FAILED) {
            return;
        }
        int idx = path.indexOf(e);
        if (idx >= 0) {
            List<ModuleEntry> cycle = path.subList(idx, path.size());
            StringBuilder sb = new StringBuilder("Dependency cycle: ");
            cycle.forEach(c -> sb.append(c.descriptor.id()).append(" -> "));
            sb.append(e.descriptor.id());
            for (ModuleEntry c : cycle) {
                c.fail(sb.toString());
            }
            return;
        }
        path.add(e);
        List<String> deps = new ArrayList<>(e.descriptor.depends());
        deps.addAll(e.descriptor.softDepends());
        for (String id : deps) {
            ModuleEntry d = byId.get(id);
            if (d != null) {
                visit(d, byId, done, path, ordered);
            }
        }
        path.remove(path.size() - 1);
        done.add(e);
        ordered.add(e);
    }

    // ---- per-module steps ---------------------------------------------

    private void load(ModuleEntry e) {
        if (e.state != ModuleState.DISCOVERED) {
            return;
        }
        String id = e.descriptor.id();
        Optional<String> missing = e.descriptor.depends().stream().filter(d -> stateOf(d) != ModuleState.LOADED && stateOf(d) != ModuleState.ENABLED).findFirst();
        if (missing.isPresent()) {
            e.fail("Dependency '" + missing.get() + "' is not available");
            return;
        }
        Logger moduleLogger = log.logger(id);
        try {
            List<ModuleClassLoader> depLoaders = new ArrayList<>();
            for (String dep : concat(e.descriptor.depends(), e.descriptor.softDepends())) {
                find(dep).map(m -> ((ModuleEntry) m).loader).ifPresent(depLoaders::add);
            }
            e.loader = new ModuleClassLoader(id, classPath(e), apiLoader, ui.qtLoader(), depLoaders);
            Class<?> mainClass = Class.forName(e.descriptor.mainClass(), true, e.loader);
            if (!Module.class.isAssignableFrom(mainClass)) {
                throw new IllegalArgumentException(e.descriptor.mainClass() + " does not extend " + Module.class.getName());
            }
            Module module = (Module) mainClass.getDeclaredConstructor().newInstance();
            e.events = eventBus.view(id, moduleLogger);
            Path folder = configDir.resolve(id);
            e.timers = new TimersImpl(id, e.loader, moduleLogger);
            e.settings = new SettingsImpl(new JsonStore(folder.resolve("settings.json"), moduleLogger), e.timers, moduleLogger);
            module.initialize(new ModuleContextImpl(e.descriptor, moduleLogger, e.events, teamSpeak, configDir, this, ui.forModule(id, moduleLogger),
                    ui.hooks(id, moduleLogger), ui.audio(id, e.events, moduleLogger),
                    ui.widgets(id, moduleLogger), new CommandsImpl(e.descriptor.name(), e.events, teamSpeak, moduleLogger),
                    new PeersImpl(id, e.events, teamSpeak), e.settings, new JsonStore(folder.resolve("store.json"), moduleLogger), e.timers));
            e.instance = module;
            runStep(e, Module::onLoad);
            e.state = ModuleState.LOADED;
        } catch (Throwable t) {
            Throwable cause = unwrap(t);
            moduleLogger.error("Failed to load {}", id, cause);
            cleanup(e);
            e.fail("Load failed: " + describe(cause));
        }
    }

    private void enable(ModuleEntry e) {
        if (e.state != ModuleState.LOADED) {
            return;
        }
        String id = e.descriptor.id();
        Optional<String> missing = e.descriptor.depends().stream().filter(d -> stateOf(d) != ModuleState.ENABLED).findFirst();
        if (missing.isPresent()) {
            cleanup(e);
            e.fail("Dependency '" + missing.get() + "' is not enabled");
            return;
        }
        long start = System.nanoTime();
        try {
            runStep(e, Module::onEnable);
            e.enabledAt = System.nanoTime();
            e.startMillis = (e.enabledAt - start) / 1_000_000;
            e.state = ModuleState.ENABLED;
            logger.info("Enabled {} {} in {} ms", id, e.descriptor.version(), e.startMillis);
        } catch (Throwable t) {
            Throwable cause = unwrap(t);
            log.logger(id).error("Failed to enable {}", id, cause);
            try {
                runStep(e, Module::onDisable);
            } catch (Throwable ignored) {
                // best effort
            }
            cleanup(e);
            e.fail("Enable failed: " + describe(cause));
        }
    }

    /** Runs a lifecycle method with the module's class loader as context class loader. */
    private static void runStep(ModuleEntry e, LifecycleStep step) throws Exception {
        Thread thread = Thread.currentThread();
        ClassLoader previous = thread.getContextClassLoader();
        thread.setContextClassLoader(e.loader);
        try {
            step.run(e.instance);
        } finally {
            thread.setContextClassLoader(previous);
        }
    }

    private void cleanup(ModuleEntry e) {
        eventBus.removeOwner(e.descriptor.id());
        ui.removeOwner(e.descriptor.id());
        if (e.timers != null) {
            e.timers.close();
        }
        e.timers = null;
        e.settings = null;
        e.events = null;
        e.instance = null;
        if (e.loader != null) {
            try {
                e.loader.close();
            } catch (IOException ex) {
                logger.warn("Could not close class loader of {}", e.descriptor.id(), ex);
            }
            e.loader = null;
        }
    }

    private ModuleState stateOf(String id) {
        return find(id).map(ModuleInfo::state).orElse(null);
    }

    private static Throwable unwrap(Throwable t) {
        while (t instanceof InvocationTargetException && t.getCause() != null) {
            t = t.getCause();
        }
        return t;
    }

    private static String describe(Throwable t) {
        String msg = t.getMessage();
        return t.getClass().getSimpleName() + (msg != null ? ": " + msg : "");
    }

    private static List<String> concat(List<String> a, List<String> b) {
        List<String> out = new ArrayList<>(a);
        out.addAll(b);
        return out;
    }

    // ---- ModuleRegistry ---------------------------------------------------

    @Override
    public List<ModuleInfo> all() {
        return List.copyOf(entries);
    }

    @Override
    public Optional<ModuleInfo> find(String id) {
        for (ModuleEntry e : entries) {
            if (e.descriptor.id().equals(id)) {
                return Optional.of(e);
            }
        }
        return Optional.empty();
    }

    public Path modulesDir() {
        return modulesDir;
    }

    /** What a module costs, if it is running. */
    public Optional<ModuleUsage> usage(String id) {
        return find(id).map(ModuleEntry.class::cast).filter(e -> e.state == ModuleState.ENABLED).flatMap(e -> {
            ModuleClassLoader loader = e.loader;
            return loader == null ? Optional.empty() : Optional.of(ModuleUsage.of(loader, eventBus.time(id), e.enabledAt, e.startMillis));
        });
    }

    /** Looks in the background whether files are others than before, and says so in the log. */
    public void checkFiles() {
        Thread sums = new Thread(() -> entries.forEach(this::trust), "module-checksums");
        sums.setDaemon(true);
        sums.setPriority(Thread.MIN_PRIORITY);
        sums.start();
    }

    /** Checksum and signature. Reads the whole file, so not for the UI thread. */
    public Optional<ModuleTrust.Report> trust(ModuleInfo m) {
        return trust.look(m.descriptor().id(), m.file());
    }

    /** Bytes of the module's file and of its data folder. Reads the folder, so not for the UI thread. */
    public long[] diskUse(ModuleInfo m) {
        long[] size = new long[2];
        try {
            size[0] = Files.size(m.file());
            Path data = configDir.resolve(m.descriptor().id());
            if (Files.isDirectory(data)) {
                try (var files = Files.walk(data)) {
                    size[1] = files.filter(Files::isRegularFile).mapToLong(f -> f.toFile().length()).sum();
                }
            }
        } catch (IOException | java.io.UncheckedIOException ex) {
            logger.debug("Size of {}: {}", m.descriptor().id(), ex.getMessage());
        }
        return size;
    }

    public int handlerCount(String id) {
        return eventBus.handlerCount(id);
    }
}
