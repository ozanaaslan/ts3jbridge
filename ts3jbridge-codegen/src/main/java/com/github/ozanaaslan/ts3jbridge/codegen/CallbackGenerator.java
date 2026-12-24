package com.github.ozanaaslan.ts3jbridge.codegen;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.StringJoiner;

/**
 * ts3plugin_on* callbacks -> exported C++ forwarders, the Java dispatch
 * class (NativeEvents) and one event class per callback.
 */
final class CallbackGenerator {

    static final String EVENT_PACKAGE = "com.github.ozanaaslan.ts3jbridge.api.event.sdk";

    enum Kind {
        LONG, ANYID, INT, UINT, FLOAT, STRING, ENUM,
        /** short* samples, sampleCount * channels values, copied in and back out. */
        SAMPLES,
        /** const unsigned int* channelSpeakerArray, one value per channel. */
        SPEAKERS,
        /** Pointer to a single value the handlers may change. */
        INOUT_INT, INOUT_UINT, INOUT_FLOAT
    }

    record P(CHeader.Param c, Kind kind, String enumType) {
        String name() {
            return Names.javaIdent(c.name());
        }

        boolean isInOut() {
            return kind == Kind.INOUT_INT || kind == Kind.INOUT_UINT || kind == Kind.INOUT_FLOAT;
        }
    }

    record Cb(CHeader.Function c, int index, List<P> params, boolean cancellable, boolean gated, String eventClass) {
        String name() {
            return c.name();
        }

        P inOut() {
            return params.stream().filter(P::isInOut).findFirst().orElse(null);
        }

        boolean isConnectionEvent() {
            return params.stream().anyMatch(p -> p.c().name().equals("serverConnectionHandlerID") && p.kind() == Kind.LONG);
        }
    }

    /** int parameters that carry an SDK enum ("*" = any callback). */
    private static final Map<String, String> ENUM_PARAMS = Map.of(
            "onConnectStatusChangeEvent.newStatus", "ConnectStatus",
            "onTalkStatusChangeEvent.status", "TalkStatus",
            "*.visibility", "Visibility",
            "onTextMessageEvent.targetMode", "TextMessageTargetMode",
            "onUserLoggingMessageEvent.logLevel", "LogLevel");

    /**
     * Opt-in callbacks: very frequent (audio, every 20 ms per speaker) or
     * re-entrant (logging). Only called into Java while a module subscribes
     * to exactly that event type.
     */
    static final Set<String> GATED = Set.of("onEditPlaybackVoiceDataEvent", "onEditPostProcessVoiceDataEvent", "onEditMixedPlaybackVoiceDataEvent",
            "onEditCapturedVoiceDataEvent", "onCustom3dRolloffCalculationClientEvent", "onCustom3dRolloffCalculationWaveEvent",
            "onUserLoggingMessageEvent");

    private static final Map<String, String> CANCEL_DOCS = Map.of(
            "onTextMessageEvent", "Cancel to hide the message in the client.",
            "onClientPokeEvent", "Cancel to suppress the poke dialog in the client.",
            "onServerErrorEvent", "Cancel to stop the client from showing the error (e.g. for errors of your own requests).",
            "onServerPermissionErrorEvent", "Cancel to stop the client from showing the permission error.");

    private final List<Cb> callbacks = new ArrayList<>();

    CallbackGenerator(List<CHeader.Function> exports, Set<String> knownEnums) {
        int index = 0;
        for (CHeader.Function f : exports) {
            if (!(f.name().startsWith("on") || f.name().equals("currentServerConnectionChanged"))) {
                continue;
            }
            boolean cancellable = switch (f.returnType()) {
                case "void" -> false;
                case "int" -> true;
                default -> throw new IllegalStateException("Unsupported callback return type: " + f.signature());
            };
            List<P> params = new ArrayList<>();
            for (CHeader.Param p : f.params()) {
                Kind kind = kindOf(f, p);
                String enumType = null;
                if (p.type().startsWith("enum ")) {
                    enumType = p.type().substring(5);
                } else {
                    enumType = ENUM_PARAMS.getOrDefault(f.name() + "." + p.name(), ENUM_PARAMS.get("*." + p.name()));
                    if (enumType != null && kind != Kind.INT && kind != Kind.ANYID) {
                        throw new IllegalStateException("Enum override on non-int parameter " + p + " in " + f.signature());
                    }
                }
                if (enumType != null) {
                    if (!knownEnums.contains(enumType)) {
                        throw new IllegalStateException("Unknown enum " + enumType + " for " + f.name() + "." + p.name());
                    }
                    kind = Kind.ENUM;
                }
                params.add(new P(p, kind, enumType));
            }
            Cb cb = new Cb(f, index++, params, cancellable, GATED.contains(f.name()), Names.eventClass(f.name()));
            long inOuts = params.stream().filter(P::isInOut).count();
            if (inOuts > 1 || (inOuts == 1 && cancellable)) {
                throw new IllegalStateException("Unsupported callback shape: " + f.signature());
            }
            if (params.stream().anyMatch(p -> p.kind() == Kind.SAMPLES) && (f.param("sampleCount") == null || f.param("channels") == null)) {
                throw new IllegalStateException("samples without sampleCount/channels: " + f.signature());
            }
            callbacks.add(cb);
        }
    }

    List<Cb> callbacks() {
        return callbacks;
    }

    private static Kind kindOf(CHeader.Function f, CHeader.Param p) {
        if (p.type().startsWith("enum ")) {
            return Kind.ENUM;
        }
        return switch (p.type()) {
            case "uint64" -> Kind.LONG;
            case "anyID" -> Kind.ANYID;
            case "int" -> Kind.INT;
            case "unsigned int" -> Kind.UINT;
            case "float" -> Kind.FLOAT;
            case "const char*" -> Kind.STRING;
            case "short*" -> Kind.SAMPLES;
            case "const unsigned int*" -> Kind.SPEAKERS;
            case "int*" -> Kind.INOUT_INT;
            case "unsigned int*" -> Kind.INOUT_UINT;
            case "float*" -> Kind.INOUT_FLOAT;
            default -> throw new IllegalStateException("Unsupported callback parameter type '" + p.type() + "' in " + f.signature());
        };
    }

    // ---- type tables ------------------------------------------------------

    private static String nativeJavaType(P p) {
        return switch (p.kind()) {
            case LONG -> "long";
            case ANYID, INT, UINT, ENUM, INOUT_INT, INOUT_UINT -> "int";
            case FLOAT, INOUT_FLOAT -> "float";
            case STRING -> "byte[]";
            case SAMPLES -> "short[]";
            case SPEAKERS -> "int[]";
        };
    }

    private static String fieldType(P p) {
        return p.kind() == Kind.STRING ? "String" : nativeJavaType(p);
    }

    private static String sig(String javaType) {
        return switch (javaType) {
            case "long" -> "J";
            case "int" -> "I";
            case "float" -> "F";
            case "boolean" -> "Z";
            case "void" -> "V";
            case "byte[]" -> "[B";
            case "short[]" -> "[S";
            case "int[]" -> "[I";
            default -> throw new IllegalArgumentException(javaType);
        };
    }

    private static String javaReturnType(Cb cb) {
        if (cb.cancellable()) {
            return "boolean";
        }
        P io = cb.inOut();
        return io == null ? "void" : nativeJavaType(io);
    }

    static String methodSignature(Cb cb) {
        StringBuilder sb = new StringBuilder("(");
        for (P p : cb.params()) {
            sb.append(sig(nativeJavaType(p)));
        }
        return sb.append(')').append(sig(javaReturnType(cb))).toString();
    }

    // ---- C++ ------------------------------------------------------------

    String nativeSource() {
        StringBuilder sb = new StringBuilder();
        sb.append("// ").append(Out.HEADER_NOTE).append("\n");
        sb.append("// TeamSpeak -> Java: exported ts3plugin_* callbacks forwarding to\n");
        sb.append("// com.github.ozanaaslan.ts3jbridge.runtime.internal.NativeEvents.\n\n");
        sb.append("#include \"gen_support.hpp\"\n\n");
        sb.append("namespace ts3jbridge::gen {\n\n");
        sb.append("const CallbackSpec kCallbacks[] = {\n");
        for (Cb cb : callbacks) {
            sb.append("    {\"").append(cb.name()).append("\", \"").append(methodSignature(cb)).append("\", ").append(cb.gated()).append("},\n");
        }
        sb.append("};\n");
        sb.append("const int kCallbackCount = ").append(callbacks.size()).append(";\n\n");
        sb.append("}  // namespace ts3jbridge::gen\n\n");
        for (Cb cb : callbacks) {
            nativeExport(sb, cb);
        }
        return sb.toString();
    }

    private static void nativeExport(StringBuilder sb, Cb cb) {
        StringJoiner cParams = new StringJoiner(", ");
        for (P p : cb.params()) {
            cParams.add(p.c().type() + " " + p.c().name());
        }
        String cRet = cb.cancellable() ? "int" : "void";
        String fail = cb.cancellable() ? "return 0;" : "return;";
        sb.append("TS3JBRIDGE_EXPORT ").append(cRet).append(" ts3plugin_").append(cb.name()).append('(').append(cParams).append(") {\n");
        line(sb, "ts3jbridge::CallbackCall call(" + cb.index() + ");");
        line(sb, "if (!call) " + fail);
        line(sb, "JNIEnv* env = call.env();");

        StringJoiner args = new StringJoiner(", ");
        List<String> after = new ArrayList<>();
        for (P p : cb.params()) {
            String n = p.c().name();
            switch (p.kind()) {
                case LONG -> args.add("static_cast<jlong>(" + n + ")");
                case ANYID, INT, UINT, ENUM -> args.add("static_cast<jint>(" + n + ")");
                case FLOAT -> args.add("static_cast<jfloat>(" + n + ")");
                case STRING -> args.add("ts3jbridge::jni::newBytes(env, " + n + ")");
                case SAMPLES -> {
                    line(sb, "const jsize " + n + "Count = static_cast<jsize>(sampleCount) * static_cast<jsize>(channels);");
                    line(sb, "jshortArray " + n + "Java = ts3jbridge::gen::copyShorts(env, " + n + ", " + n + "Count);");
                    args.add(n + "Java");
                    after.add("if (" + n + "Java) env->GetShortArrayRegion(" + n + "Java, 0, " + n + "Count, " + n + ");");
                }
                case SPEAKERS -> args.add("ts3jbridge::gen::copyUInts(env, " + n + ", channels)");
                case INOUT_INT, INOUT_UINT -> args.add("static_cast<jint>(*" + n + ")");
                case INOUT_FLOAT -> args.add("static_cast<jfloat>(*" + n + ")");
            }
        }

        String argList = args.length() == 0 ? "" : ", " + args;
        P io = cb.inOut();
        if (cb.cancellable()) {
            line(sb, "jboolean cancelled = env->CallStaticBooleanMethod(call.cls(), call.mid()" + argList + ");");
            line(sb, "return call.ok() && cancelled == JNI_TRUE ? 1 : 0;");
        } else if (io != null) {
            String n = io.c().name();
            String javaCall = io.kind() == Kind.INOUT_FLOAT ? "CallStaticFloatMethod" : "CallStaticIntMethod";
            String jt = io.kind() == Kind.INOUT_FLOAT ? "jfloat" : "jint";
            String ct = switch (io.kind()) {
                case INOUT_FLOAT -> "float";
                case INOUT_UINT -> "unsigned int";
                default -> "int";
            };
            line(sb, jt + " updated = env->" + javaCall + "(call.cls(), call.mid()" + argList + ");");
            line(sb, "if (!call.ok()) return;");
            line(sb, "*" + n + " = static_cast<" + ct + ">(updated);");
            after.forEach(a -> line(sb, a));
        } else {
            line(sb, "env->CallStaticVoidMethod(call.cls(), call.mid()" + argList + ");");
            if (after.isEmpty()) {
                line(sb, "call.ok();");
            } else {
                line(sb, "if (!call.ok()) return;");
                after.forEach(a -> line(sb, a));
            }
        }
        sb.append("}\n\n");
    }

    private static void line(StringBuilder sb, String s) {
        sb.append("    ").append(s).append('\n');
    }

    // ---- Java: dispatcher -------------------------------------------------

    String nativeEventsSource() {
        StringBuilder sb = new StringBuilder();
        sb.append("// ").append(Out.HEADER_NOTE).append("\n");
        sb.append("package com.github.ozanaaslan.ts3jbridge.runtime.internal;\n\n");
        sb.append("import com.github.ozanaaslan.ts3jbridge.api.event.Event;\n");
        sb.append("import ").append(EVENT_PACKAGE).append(".*;\n");
        sb.append("import java.util.Map;\n\n");
        sb.append("""
                /**
                 * Entry points called by the exported ts3plugin_* functions
                 * (native/generated/callbacks.gen.cpp). Names and signatures are the
                 * native contract.
                 */
                public final class NativeEvents {

                    private NativeEvents() {}

                    /** Opt-in events and their native callback index (see NativeCallbacks.updateGates). */
                    static final Map<Class<? extends Event>, Integer> GATED = Map.ofEntries(
                """);
        StringJoiner gated = new StringJoiner(",\n");
        for (Cb cb : callbacks) {
            if (cb.gated()) {
                gated.add("            Map.entry(" + cb.eventClass() + ".class, " + cb.index() + ")");
            }
        }
        sb.append(gated).append(");\n");
        for (Cb cb : callbacks) {
            StringJoiner params = new StringJoiner(", ");
            StringJoiner ctor = new StringJoiner(", ");
            for (P p : cb.params()) {
                params.add(nativeJavaType(p) + " " + p.name());
                ctor.add(p.kind() == Kind.STRING ? "NativeBridge.string(" + p.name() + ")" : p.name());
            }
            String ret = javaReturnType(cb);
            sb.append("\n    public static ").append(ret).append(' ').append(cb.name()).append('(').append(params).append(") {\n");
            String create = "NativeCallbacks.post(new " + cb.eventClass() + "(" + ctor + "))";
            if (cb.cancellable()) {
                sb.append("        return ").append(create).append(".isCancelled();\n");
            } else if (cb.inOut() != null) {
                sb.append("        return ").append(create).append('.').append(cb.inOut().name()).append("();\n");
            } else {
                sb.append("        ").append(create).append(";\n");
            }
            sb.append("    }\n");
        }
        sb.append("}\n");
        return sb.toString();
    }

    // ---- Java: events ---------------------------------------------------

    String eventSource(Cb cb) {
        boolean connection = cb.isConnectionEvent();
        StringBuilder sb = new StringBuilder();
        sb.append("// ").append(Out.HEADER_NOTE).append("\n");
        sb.append("package ").append(EVENT_PACKAGE).append(";\n\n");
        List<String> imports = new ArrayList<>();
        imports.add(connection ? "com.github.ozanaaslan.ts3jbridge.api.event.connection.ConnectionEvent" : "com.github.ozanaaslan.ts3jbridge.api.event.Event");
        if (cb.cancellable()) {
            imports.add("com.github.ozanaaslan.ts3jbridge.api.event.Cancellable");
        }
        if (cb.gated()) {
            imports.add("com.github.ozanaaslan.ts3jbridge.api.event.HighFrequencyEvent");
        }
        if (cb.params().stream().anyMatch(p -> p.kind() == Kind.ENUM)) {
            imports.add("com.github.ozanaaslan.ts3jbridge.api.sdk.*");
        }
        if (cb.params().stream().anyMatch(p -> p.kind() == Kind.SAMPLES || p.kind() == Kind.SPEAKERS)) {
            imports.add("java.util.Arrays");
        }
        imports.stream().sorted().forEach(i -> sb.append("import ").append(i).append(";\n"));
        sb.append("\n/**\n * TeamSpeak callback {@code ").append(cb.c().signature().replace("@", "&#64;")).append("}.\n");
        if (cb.cancellable()) {
            sb.append(" *\n * <p>").append(CANCEL_DOCS.getOrDefault(cb.name(), "Cancel to suppress the client's default handling.")).append('\n');
        }
        if (cb.gated()) {
            sb.append(" *\n * <p>Opt-in event: only delivered to handlers subscribed to this exact type, and only fired while\n");
            sb.append(" * such a handler exists. Handlers run on TeamSpeak's audio or logging thread: keep them fast.\n");
        }
        if (connection) {
            sb.append(" *\n * <p>{@code serverConnectionHandlerID} is {@link #connectionId()}.\n");
        }
        sb.append(" */\n");
        StringJoiner impls = new StringJoiner(", ");
        if (cb.cancellable()) {
            impls.add("Cancellable");
        }
        if (cb.gated()) {
            impls.add("HighFrequencyEvent");
        }
        sb.append("public final class ").append(cb.eventClass()).append(" extends ").append(connection ? "ConnectionEvent" : "Event");
        if (impls.length() > 0) {
            sb.append(" implements ").append(impls);
        }
        sb.append(" {\n\n");

        List<P> fields = cb.params().stream().filter(p -> !(connection && p.c().name().equals("serverConnectionHandlerID"))).toList();
        for (P p : fields) {
            sb.append("    private ").append(p.isInOut() ? "" : "final ").append(fieldType(p)).append(' ').append(p.name()).append(";\n");
        }
        if (cb.cancellable()) {
            sb.append("    private boolean cancelled;\n");
        }

        StringJoiner ctorParams = new StringJoiner(", ");
        for (P p : cb.params()) {
            ctorParams.add(fieldType(p) + " " + p.name());
        }
        sb.append("\n    public ").append(cb.eventClass()).append('(').append(ctorParams).append(") {\n");
        if (connection) {
            sb.append("        super(serverConnectionHandlerID);\n");
        }
        for (P p : fields) {
            sb.append("        this.").append(p.name()).append(" = ").append(p.name()).append(";\n");
        }
        sb.append("    }\n");

        for (P p : fields) {
            String n = p.name();
            switch (p.kind()) {
                case ENUM -> {
                    sb.append("\n    /** {@code ").append(p.c().name()).append("} as enum, or null for a value this SDK version does not know. */\n");
                    sb.append("    public ").append(p.enumType()).append(' ').append(n).append("() {\n");
                    sb.append("        return ").append(p.enumType()).append(".fromNative(").append(n).append(");\n    }\n");
                    sb.append("\n    /** Raw native value of {@code ").append(p.c().name()).append("}. */\n");
                    sb.append("    public int ").append(n).append("Value() {\n        return ").append(n).append(";\n    }\n");
                }
                case SAMPLES -> {
                    sb.append("\n    /**\n     * Interleaved 16-bit samples ({@code sampleCount * channels} values). Modify the array\n");
                    sb.append("     * in place to change the audio; changes are copied back to TeamSpeak after all handlers ran.\n     */\n");
                    sb.append("    public short[] ").append(n).append("() {\n        return ").append(n).append(";\n    }\n");
                }
                default -> {
                    sb.append("\n    public ").append(fieldType(p)).append(' ').append(n).append("() {\n        return ").append(n).append(";\n    }\n");
                    if (p.isInOut()) {
                        sb.append("\n    /** Changes {@code *").append(p.c().name()).append("} as seen by TeamSpeak after all handlers ran. */\n");
                        sb.append("    public void set").append(Names.capitalize(n)).append('(').append(fieldType(p)).append(' ').append(n).append(") {\n");
                        sb.append("        this.").append(n).append(" = ").append(n).append(";\n    }\n");
                    }
                }
            }
        }

        if (cb.cancellable()) {
            sb.append("""

                        @Override
                        public boolean isCancelled() {
                            return cancelled;
                        }

                        @Override
                        public void setCancelled(boolean cancelled) {
                            this.cancelled = cancelled;
                        }
                    """);
        }

        sb.append("\n    @Override\n    public String toString() {\n        return \"").append(cb.eventClass()).append("{\"");
        boolean first = true;
        if (connection) {
            sb.append(" + \"connectionId=\" + Long.toUnsignedString(connectionId())");
            first = false;
        }
        for (P p : fields) {
            String value = switch (p.kind()) {
                case SAMPLES -> "\"short[\" + " + p.name() + ".length + \"]\"";
                case SPEAKERS -> "Arrays.toString(" + p.name() + ")";
                case ENUM -> p.name() + "()";
                case LONG -> "Long.toUnsignedString(" + p.name() + ")";
                default -> p.name();
            };
            sb.append(" + \"").append(first ? "" : ", ").append(p.name()).append("=\" + ").append(value);
            first = false;
        }
        if (cb.cancellable()) {
            sb.append(" + \"").append(first ? "" : ", ").append("cancelled=\" + cancelled");
        }
        sb.append(" + \"}\";\n    }\n}\n");
        return sb.toString();
    }

    void generate(Path apiGenerated, Path runtimeGenerated, Path nativeGenerated, Out out) {
        Path events = apiGenerated.resolve(EVENT_PACKAGE.replace('.', '/'));
        for (Cb cb : callbacks) {
            out.write(events.resolve(cb.eventClass() + ".java"), eventSource(cb));
        }
        out.write(runtimeGenerated.resolve("com/github/ozanaaslan/ts3jbridge/runtime/internal/NativeEvents.java"), nativeEventsSource());
        out.write(nativeGenerated.resolve("callbacks.gen.cpp"), nativeSource());
    }
}
