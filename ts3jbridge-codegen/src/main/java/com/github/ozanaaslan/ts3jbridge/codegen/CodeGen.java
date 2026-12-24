package com.github.ozanaaslan.ts3jbridge.codegen;

import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * Entry point: {@code CodeGen <sdk include dir> <plugin.h> <repository root>}.
 *
 * <p>Outputs (all committed, regenerated on every Maven build):
 * <ul>
 *   <li>{@code ts3jbridge-sdk/src/generated/java}: SDK enums, Ts3Errors, Ts3Functions, events</li>
 *   <li>{@code ts3jbridge-runtime/src/generated/java}: NativeEvents, NativeFunctions, Ts3FunctionsImpl</li>
 *   <li>{@code native/generated}: callbacks.gen.cpp, functions.gen.cpp</li>
 * </ul>
 */
public final class CodeGen {

    /** Headers whose enums are generated, in dependency order. */
    static final List<String> ENUM_HEADERS = List.of("teamspeak/public_definitions.h", "teamspeak/public_rare_definitions.h",
            "plugin_definitions.h", "teamlog/logtypes.h", "teamspeak/public_errors.h", "teamspeak/public_errors_rare.h");

    record Model(List<CHeader.CEnum> enums, FunctionGenerator functions, CallbackGenerator callbacks) {}

    private CodeGen() {}

    static Model load(Path include, Path pluginHeader) throws Exception {
        Map<String, String> headers = new LinkedHashMap<>();
        for (String h : ENUM_HEADERS) {
            headers.put(h, CHeader.read(include.resolve(h)));
        }
        List<CHeader.CEnum> enums = CHeader.parseEnums(headers);
        Set<String> enumNames = enums.stream().map(CHeader.CEnum::name).collect(Collectors.toSet());
        FunctionGenerator functions = new FunctionGenerator(CHeader.parseFunctionTable(CHeader.read(include.resolve("ts3_functions.h"))));
        CallbackGenerator callbacks = new CallbackGenerator(CHeader.parseExports(CHeader.read(pluginHeader)), enumNames);
        return new Model(enums, functions, callbacks);
    }

    public static void main(String[] args) throws Exception {
        if (args.length != 3) {
            System.err.println("usage: CodeGen <sdk include dir> <plugin.h> <repository root>");
            System.exit(2);
        }
        Path include = Path.of(args[0]);
        Path root = Path.of(args[2]);
        if (!java.nio.file.Files.isDirectory(include)) {
            System.out.println("ts3jbridge-codegen: no TeamSpeak SDK in " + include.normalize() + ", using the committed generated code. CMake downloads the SDK.");
            return;
        }
        Model model = load(include, Path.of(args[1]));

        Path apiGenerated = root.resolve("ts3jbridge-sdk/src/generated/java");
        Path runtimeGenerated = root.resolve("ts3jbridge-runtime/src/generated/java");
        Path nativeGenerated = root.resolve("native/generated");
        Out out = new Out(List.of(apiGenerated, runtimeGenerated, nativeGenerated));

        EnumGenerator.generate(model.enums(), apiGenerated, out);
        model.functions().generate(apiGenerated, runtimeGenerated, nativeGenerated, out);
        model.callbacks().generate(apiGenerated, runtimeGenerated, nativeGenerated, out);
        int removed = out.finish();

        System.out.printf("ts3jbridge-codegen: %d enums, %d client functions (%d skipped: %s), %d callbacks -> %d files (%d changed, %d stale removed)%n",
                model.enums().size(), model.functions().functions().size(), FunctionGenerator.SKIPPED.size(),
                String.join(", ", FunctionGenerator.SKIPPED.keySet()), model.callbacks().callbacks().size(), out.writtenCount(),
                out.changedCount(), removed);
    }
}
