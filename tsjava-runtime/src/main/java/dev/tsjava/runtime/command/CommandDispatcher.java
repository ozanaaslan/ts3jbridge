package dev.tsjava.runtime.command;

import dev.tsjava.api.module.ModuleInfo;
import dev.tsjava.api.module.ModuleState;
import dev.tsjava.runtime.TsJavaRuntime;
import java.time.Duration;
import java.time.Instant;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;

/**
 * Handles {@code /tsjava <subcommand>} typed in a TeamSpeak chat tab.
 * Module-registered subcommands arrive in a later step.
 */
public final class CommandDispatcher {

    private final TsJavaRuntime runtime;

    public CommandDispatcher(TsJavaRuntime runtime) {
        this.runtime = runtime;
    }

    /** @return true if handled (always, for the tsjava keyword). */
    public boolean handle(long connectionId, String line) {
        String[] parts = line == null ? new String[0] : line.trim().split("\\s+");
        String sub = parts.length == 0 || parts[0].isEmpty() ? "help" : parts[0].toLowerCase(Locale.ROOT);
        List<String> args = parts.length > 1 ? Arrays.asList(parts).subList(1, parts.length) : List.of();
        switch (sub) {
            case "list", "modules" -> list();
            case "info" -> info(args);
            case "reload" -> {
                if (args.isEmpty()) {
                    reload();
                } else {
                    moduleOp(args, "reload", runtime.modules()::reload);
                }
            }
            case "enable" -> moduleOp(args, "enable", runtime.modules()::enable);
            case "disable" -> moduleOp(args, "disable", runtime.modules()::disable);
            case "manager", "gui" -> {
                if (args.contains("refresh")) {
                    runtime.refreshManager();
                } else {
                    runtime.openManager();
                }
            }
            case "ui" -> runtime.ui().forOwner("tsjava", runtime.logger()).describe().thenAccept(tree -> {
                runtime.logger().info("Main window:\n{}", tree);
                print("Main window outline written to tsjava/logs/latest.log (" + tree.lines().count() + " lines). UI: " + runtime.ui().describe());
            });
            case "survey" -> print(runtime.survey().toggle()
                    ? "Recording what the client is made of into tsjava/logs/client-survey.txt (names only, no contents). "
                            + "Open the windows and menus you are interested in, then run /tsjava survey again."
                    : "Survey stopped. See tsjava/logs/client-survey.txt");
            case "diag", "version" -> diag();
            default -> help();
        }
        return true;
    }

    private void help() {
        print("[b]TSJava commands[/b]\n"
                + "/tsjava list - installed modules\n"
                + "/tsjava info <module> - details of a module\n"
                + "/tsjava manager [refresh] - open the module manager window, or build it anew\n"
                + "/tsjava reload [module] - reload one module, or all modules from the modules folder\n"
                + "/tsjava enable|disable <module> - start or stop a module (remembered across restarts)\n"
                + "/tsjava ui - write an outline of the client window to the log (for UI hooks)\n"
                + "/tsjava survey - record the client's classes, signals and slots to a file (start/stop)\n"
                + "/tsjava diag - versions and runtime diagnostics");
    }

    private void list() {
        List<ModuleInfo> modules = runtime.modules().all();
        if (modules.isEmpty()) {
            print("No modules installed. Put modules (.jar or .js files) into " + runtime.modulesDir() + " and run /tsjava reload.");
            return;
        }
        StringBuilder sb = new StringBuilder("[b]Modules (" + modules.size() + ")[/b]");
        for (ModuleInfo m : modules) {
            sb.append('\n').append(stateBadge(m.state())).append(' ').append("[b]").append(m.descriptor().id()).append("[/b] ")
                    .append(m.descriptor().version());
            m.failure().ifPresent(f -> sb.append(" - ").append(f));
        }
        print(sb.toString());
    }

    private void info(List<String> args) {
        if (args.isEmpty()) {
            print("Usage: /tsjava info <module>");
            return;
        }
        runtime.modules().find(args.get(0)).ifPresentOrElse(m -> {
            var d = m.descriptor();
            StringBuilder sb = new StringBuilder();
            sb.append("[b]").append(d.name()).append("[/b] (").append(d.id()).append(") ").append(d.version());
            sb.append("\nState: ").append(stateBadge(m.state()));
            m.failure().ifPresent(f -> sb.append("\nFailure: ").append(f));
            if (!d.description().isEmpty()) {
                sb.append("\n").append(d.description());
            }
            if (!d.authors().isEmpty()) {
                sb.append("\nAuthors: ").append(String.join(", ", d.authors()));
            }
            sb.append("\nMain class: ").append(d.mainClass());
            if (!d.depends().isEmpty()) {
                sb.append("\nDepends: ").append(String.join(", ", d.depends()));
            }
            if (!d.softDepends().isEmpty()) {
                sb.append("\nSoft depends: ").append(String.join(", ", d.softDepends()));
            }
            sb.append("\nEvent handlers: ").append(runtime.modules().handlerCount(d.id()));
            sb.append("\nFile: ").append(m.file());
            print(sb.toString());
        }, () -> print("No module with id '" + args.get(0) + "'. See /tsjava list."));
    }

    private void reload() {
        print("Reloading modules...");
        // Not on TeamSpeak's thread: stopping modules can take a while.
        runtime.runModuleOp("Reload all modules", () -> {
            runtime.modules().reloadAll();
            list();
        });
    }

    private void diag() {
        Runtime rt = Runtime.getRuntime();
        long usedMb = (rt.totalMemory() - rt.freeMemory()) / (1024 * 1024);
        long maxMb = rt.maxMemory() / (1024 * 1024);
        List<ModuleInfo> modules = runtime.modules().all();
        long enabled = modules.stream().filter(m -> m.state() == ModuleState.ENABLED).count();
        Duration up = Duration.between(runtime.startedAt(), Instant.now());
        print("[b]TSJava diagnostics[/b]"
                + "\nTSJava: runtime " + runtime.runtimeVersion() + ", native " + runtime.nativeVersion() + ", platform " + runtime.platform()
                + "\nTeamSpeak client lib: " + runtime.teamSpeak().clientLibVersion()
                + "\nJava: " + Runtime.version() + " (" + System.getProperty("java.vendor") + ")"
                + "\nJava home: " + System.getProperty("java.home")
                + "\nOS: " + System.getProperty("os.name") + " " + System.getProperty("os.version") + " (" + System.getProperty("os.arch") + ")"
                + "\nHeap: " + usedMb + " MB used / " + maxMb + " MB max"
                + "\nUI: " + runtime.ui().describe()
                + "\nModules: " + enabled + " enabled / " + modules.size() + " installed"
                + "\nData folder: " + runtime.baseDir()
                + "\nUptime: " + up.toMinutes() + " min");
    }

    private static String stateBadge(ModuleState state) {
        String color = switch (state) {
            case ENABLED -> "green";
            case FAILED -> "red";
            case LOADED, DISCOVERED -> "orange";
            case DISABLED -> "gray";
        };
        return "[color=" + color + "]" + state + "[/color]";
    }

    private void moduleOp(List<String> args, String verb, java.util.function.Consumer<String> op) {
        if (args.isEmpty()) {
            print("Usage: /tsjava " + verb + " <module>");
            return;
        }
        String id = args.get(0);
        if (runtime.modules().find(id).isEmpty()) {
            print("No module '" + id + "'. See /tsjava list");
            return;
        }
        runtime.runModuleOp(verb + " " + id, () -> {
            op.accept(id);
            runtime.modules().find(id).ifPresent(m -> print(stateBadge(m.state()) + " [b]" + id + "[/b]" + m.failure().map(f -> " - " + f).orElse("")));
        });
    }

    private void print(String message) {
        runtime.teamSpeak().printToCurrentTab(message);
    }
}
