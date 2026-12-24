package com.github.ozanaaslan.ts3jbridge.codegen;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.StringJoiner;

/**
 * TS3Functions (client functions) -> JNI natives (C++), the {@code Ts3Functions}
 * API interface and its runtime implementation.
 *
 * <p>Every C parameter is classified by its type and name. Pointer outputs
 * become return values (a record when there are several), error codes become
 * {@code TeamSpeakException}, buffer sizes and array lengths are filled in
 * automatically.
 */
final class FunctionGenerator {

    enum Kind {
        // inputs
        LONG, ANYID, INT, UINT, SIZE, FLOAT, DOUBLE, ENUM, STRING, STRING_ARRAY, STRING_ARRAY_MUT,
        ANYID_ARRAY, LONG_ARRAY, UINT_ARRAY, INT_ARRAY, VECTOR, SHORTS, SHORTS_INOUT,
        // filled in by the generated code
        BUFFER_SIZE, ARRAY_SIZE, NULL_PTR,
        // outputs
        OUT_LONG, OUT_INT, OUT_ANYID, OUT_UINT, OUT_SIZE, OUT_USHORT, OUT_FLOAT, OUT_DOUBLE, OUT_STRING, OUT_BUFFER,
        OUT_LONG_ARRAY, OUT_ANYID_ARRAY, OUT_STRING_ARRAY, OUT_STRING_PAIR, OUT_STRING_PAIR_ARRAY,
        /** uint64 return value (not an error code). */
        RET_LONG;

        boolean isOutput() {
            return name().startsWith("OUT_") || this == RET_LONG;
        }

        boolean isHidden() {
            return this == BUFFER_SIZE || this == ARRAY_SIZE || this == NULL_PTR;
        }

        boolean isInput() {
            return !isOutput() && !isHidden();
        }

        boolean isNumericArray() {
            return this == ANYID_ARRAY || this == LONG_ARRAY || this == UINT_ARRAY || this == INT_ARRAY;
        }
    }

    record P(CHeader.Param c, Kind kind, String enumType, boolean sized) {
        String name() {
            return c == null ? "result" : Names.javaIdent(c.name());
        }
    }

    record Fn(CHeader.Function c, List<P> params, boolean errorReturn, List<P> outputs) {
        String name() {
            return c.name();
        }

        String resultRecord() {
            return Names.capitalize(c.name()) + "Result";
        }
    }

    /** Functions that need hand-written bindings (or are internal). */
    static final Map<String, String> SKIPPED = Map.of(
            "freeMemory", "memory is freed by the generated code",
            "getBookmarkList", "nested union structure; hand-written binding planned",
            "getHotkeyFromKeyword", "caller-allocated string matrix; hand-written binding planned");

    private static final Map<String, Kind> PARAM_OVERRIDES = Map.of(
            "getChannelIDFromChannelNames.channelNameArray", Kind.STRING_ARRAY_MUT,
            "getDefaultPlaybackDevice.result", Kind.OUT_STRING_PAIR,
            "getDefaultCaptureDevice.result", Kind.OUT_STRING_PAIR);

    private static final Set<String> BUFFER_SIZE_NAMES = Set.of("maxLen", "max_len");

    private final List<Fn> functions = new ArrayList<>();

    FunctionGenerator(List<CHeader.Function> table) {
        for (CHeader.Function f : table) {
            if (!SKIPPED.containsKey(f.name())) {
                functions.add(classify(f));
            }
        }
    }

    List<Fn> functions() {
        return functions;
    }

    // ---- classification ---------------------------------------------------

    static Fn classify(CHeader.Function f) {
        boolean hasArraySize = f.params().stream().anyMatch(p -> p.name().equals("arraySize") && p.type().equals("int"));
        List<P> params = new ArrayList<>();
        for (CHeader.Param p : f.params()) {
            Kind kind = PARAM_OVERRIDES.get(f.name() + "." + p.name());
            String enumType = null;
            if (kind == null) {
                kind = kindOf(f, p);
            }
            if (kind == Kind.ENUM) {
                enumType = p.type().substring("enum ".length());
            }
            params.add(new P(p, kind, enumType, hasArraySize && kind.isNumericArray()));
        }
        boolean errorReturn = switch (f.returnType()) {
            case "unsigned int" -> true;
            case "void" -> false;
            case "uint64" -> {
                params.add(new P(null, Kind.RET_LONG, null, false));
                yield false;
            }
            default -> throw new IllegalStateException("Unsupported return type in " + f.signature());
        };
        List<P> outputs = params.stream().filter(p -> p.kind().isOutput()).toList();
        return new Fn(f, params, errorReturn, outputs);
    }

    private static Kind kindOf(CHeader.Function f, CHeader.Param p) {
        String t = p.type();
        if (t.startsWith("enum ") && !t.endsWith("*")) {
            return Kind.ENUM;
        }
        return switch (t) {
            case "uint64" -> Kind.LONG;
            case "anyID" -> Kind.ANYID;
            case "int" -> p.name().equals("arraySize") ? Kind.ARRAY_SIZE : Kind.INT;
            case "unsigned int" -> Kind.UINT;
            case "size_t" -> BUFFER_SIZE_NAMES.contains(p.name()) ? Kind.BUFFER_SIZE : Kind.SIZE;
            case "float" -> Kind.FLOAT;
            case "double" -> Kind.DOUBLE;
            case "const char*" -> Kind.STRING;
            case "const char**" -> Kind.STRING_ARRAY;
            case "const anyID*" -> Kind.ANYID_ARRAY;
            case "const uint64*" -> Kind.LONG_ARRAY;
            case "const unsigned int*" -> Kind.UINT_ARRAY;
            case "const int*" -> Kind.INT_ARRAY;
            case "const TS3_VECTOR*" -> Kind.VECTOR;
            case "const short*" -> Kind.SHORTS;
            case "short*" -> Kind.SHORTS_INOUT;
            case "void*" -> Kind.NULL_PTR;
            case "char*" -> Kind.OUT_BUFFER;
            case "char**" -> Kind.OUT_STRING;
            case "uint64*" -> Kind.OUT_LONG;
            case "int*" -> Kind.OUT_INT;
            case "anyID*" -> Kind.OUT_ANYID;
            case "unsigned int*" -> Kind.OUT_UINT;
            case "size_t*" -> Kind.OUT_SIZE;
            case "unsigned short*" -> Kind.OUT_USHORT;
            case "float*" -> Kind.OUT_FLOAT;
            case "double*" -> Kind.OUT_DOUBLE;
            case "uint64**" -> Kind.OUT_LONG_ARRAY;
            case "anyID**" -> Kind.OUT_ANYID_ARRAY;
            case "char***" -> Kind.OUT_STRING_ARRAY;
            case "char****" -> Kind.OUT_STRING_PAIR_ARRAY;
            default -> throw new IllegalStateException("Unsupported parameter type '" + t + "' in " + f.signature()
                    + " (add a rule or list the function in FunctionGenerator.SKIPPED)");
        };
    }

    // ---- type tables --------------------------------------------------------

    /** Type in the public API. */
    static String apiType(P p) {
        return switch (p.kind()) {
            case LONG, OUT_LONG, RET_LONG -> "long";
            case ANYID, INT, UINT, SIZE, OUT_INT, OUT_ANYID, OUT_UINT, OUT_SIZE, OUT_USHORT -> "int";
            case FLOAT, OUT_FLOAT -> "float";
            case DOUBLE, OUT_DOUBLE -> "double";
            case ENUM -> p.enumType();
            case STRING, OUT_STRING, OUT_BUFFER -> "String";
            case STRING_ARRAY, STRING_ARRAY_MUT, OUT_STRING_ARRAY, OUT_STRING_PAIR -> "String[]";
            case OUT_STRING_PAIR_ARRAY -> "String[][]";
            case ANYID_ARRAY, UINT_ARRAY, INT_ARRAY, OUT_ANYID_ARRAY -> "int[]";
            case LONG_ARRAY, OUT_LONG_ARRAY -> "long[]";
            case VECTOR -> "Vector3";
            case SHORTS, SHORTS_INOUT -> "short[]";
            case BUFFER_SIZE, ARRAY_SIZE, NULL_PTR -> throw new IllegalArgumentException("hidden");
        };
    }

    /** Type used across JNI (strings as UTF-8 byte arrays, enums as int). */
    static String nativeType(P p) {
        return switch (p.kind()) {
            case ENUM -> "int";
            case VECTOR -> "float[]";
            default -> apiType(p).replace("String", "byte[]");
        };
    }

    static String jniType(String javaType) {
        if (javaType.endsWith("[][]")) {
            return "jobjectArray";
        }
        return switch (javaType) {
            case "void" -> "void";
            case "long" -> "jlong";
            case "int" -> "jint";
            case "float" -> "jfloat";
            case "double" -> "jdouble";
            case "byte[]" -> "jbyteArray";
            case "short[]" -> "jshortArray";
            case "int[]" -> "jintArray";
            case "long[]" -> "jlongArray";
            case "float[]" -> "jfloatArray";
            case "double[]" -> "jdoubleArray";
            default -> throw new IllegalArgumentException(javaType);
        };
    }

    static String jniSig(String javaType) {
        if (javaType.endsWith("[]")) {
            return "[" + jniSig(javaType.substring(0, javaType.length() - 2));
        }
        return switch (javaType) {
            case "void" -> "V";
            case "long" -> "J";
            case "int" -> "I";
            case "float" -> "F";
            case "double" -> "D";
            case "byte" -> "B";
            case "short" -> "S";
            default -> throw new IllegalArgumentException(javaType);
        };
    }

    // ---- C++ ------------------------------------------------------------

    String nativeSource() {
        StringBuilder sb = new StringBuilder();
        sb.append("// ").append(Out.HEADER_NOTE).append("\n");
        sb.append("// Java -> TeamSpeak: one JNI native per TS3Functions entry, bound to\n");
        sb.append("// com.github.ozanaaslan.ts3jbridge.runtime.internal.NativeFunctions with RegisterNatives.\n\n");
        sb.append("#include \"gen_support.hpp\"\n\n");
        sb.append("namespace {\n\n");
        for (Fn fn : functions) {
            nativeFunction(sb, fn);
        }
        sb.append("}  // namespace\n\n");
        sb.append("namespace ts3jbridge::gen {\n\n");
        sb.append("const JNINativeMethod kFunctionNatives[] = {\n");
        for (Fn fn : functions) {
            sb.append("    {const_cast<char*>(\"").append(fn.name()).append("\"), const_cast<char*>(\"").append(nativeSignature(fn))
                    .append("\"), reinterpret_cast<void*>(&n_").append(fn.name()).append(")},\n");
        }
        sb.append("};\n");
        sb.append("const int kFunctionNativeCount = ").append(functions.size()).append(";\n\n");
        sb.append("}  // namespace ts3jbridge::gen\n");
        return sb.toString();
    }

    private static String nativeReturnType(Fn fn) {
        return fn.outputs().size() == 1 ? nativeType(fn.outputs().get(0)) : "void";
    }

    static String nativeSignature(Fn fn) {
        StringBuilder sb = new StringBuilder("(");
        for (P p : fn.params()) {
            if (p.kind().isInput()) {
                sb.append(jniSig(nativeType(p)));
            }
        }
        if (fn.outputs().size() > 1) {
            for (P p : fn.outputs()) {
                sb.append(jniSig(nativeType(p) + "[]"));
            }
        }
        return sb.append(')').append(jniSig(nativeReturnType(fn))).toString();
    }

    private static void nativeFunction(StringBuilder sb, Fn fn) {
        String ret = jniType(nativeReturnType(fn));
        sb.append("// ").append(fn.c().signature()).append('\n');
        sb.append(ret).append(" JNICALL n_").append(fn.name()).append("(JNIEnv* env, jclass");
        List<P> params = fn.params();
        for (int i = 0; i < params.size(); i++) {
            P p = params.get(i);
            if (p.kind().isInput()) {
                sb.append(", ").append(jniType(nativeType(p))).append(" a").append(i);
            }
        }
        boolean multi = fn.outputs().size() > 1;
        if (multi) {
            for (int i = 0; i < params.size(); i++) {
                if (params.get(i).kind().isOutput()) {
                    sb.append(", ").append(jniType(nativeType(params.get(i)) + "[]")).append(" h").append(i);
                }
            }
        }
        sb.append(") {\n");

        int firstSized = -1;
        for (int i = 0; i < params.size(); i++) {
            if (params.get(i).sized()) {
                firstSized = i;
                break;
            }
        }

        StringJoiner args = new StringJoiner(", ");
        for (int i = 0; i < params.size(); i++) {
            P p = params.get(i);
            String a = "a" + i;
            String v = "v" + i;
            String o = "o" + i;
            switch (p.kind()) {
                case LONG -> args.add("static_cast<uint64>(" + a + ")");
                case ANYID -> args.add("static_cast<anyID>(" + a + ")");
                case INT -> args.add("static_cast<int>(" + a + ")");
                case UINT -> args.add("static_cast<unsigned int>(" + a + ")");
                case SIZE -> args.add("static_cast<size_t>(" + a + ")");
                case FLOAT -> args.add("static_cast<float>(" + a + ")");
                case DOUBLE -> args.add("static_cast<double>(" + a + ")");
                case ENUM -> args.add("static_cast<enum " + p.enumType() + ">(" + a + ")");
                case STRING -> {
                    line(sb, "ts3jbridge::gen::InString " + v + "(env, " + a + ");");
                    args.add(v + ".get()");
                }
                case STRING_ARRAY, STRING_ARRAY_MUT -> {
                    line(sb, "ts3jbridge::gen::InStringArray " + v + "(env, " + a + ");");
                    args.add(p.kind() == Kind.STRING_ARRAY_MUT ? "const_cast<char**>(" + v + ".get())" : v + ".get()");
                }
                case ANYID_ARRAY -> {
                    line(sb, "ts3jbridge::gen::InIntArray<anyID> " + v + "(env, " + a + ", " + !p.sized() + ");");
                    args.add(v + ".get()");
                }
                case UINT_ARRAY -> {
                    line(sb, "ts3jbridge::gen::InIntArray<unsigned int> " + v + "(env, " + a + ", " + !p.sized() + ");");
                    args.add(v + ".get()");
                }
                case INT_ARRAY -> {
                    line(sb, "ts3jbridge::gen::InIntArray<int> " + v + "(env, " + a + ", " + !p.sized() + ");");
                    args.add(v + ".get()");
                }
                case LONG_ARRAY -> {
                    line(sb, "ts3jbridge::gen::InLongArray " + v + "(env, " + a + ", " + !p.sized() + ");");
                    args.add(v + ".get()");
                }
                case VECTOR -> {
                    line(sb, "ts3jbridge::gen::InVector " + v + "(env, " + a + ");");
                    args.add(v + ".get()");
                }
                case SHORTS, SHORTS_INOUT -> {
                    line(sb, "ts3jbridge::gen::InShorts " + v + "(env, " + a + ", " + (p.kind() == Kind.SHORTS_INOUT) + ");");
                    args.add(v + ".get()");
                }
                case BUFFER_SIZE -> args.add("ts3jbridge::gen::kBufferSize");
                case ARRAY_SIZE -> {
                    if (firstSized < 0) {
                        throw new IllegalStateException("arraySize without array in " + fn.c().signature());
                    }
                    args.add("static_cast<int>(v" + firstSized + ".size())");
                }
                case NULL_PTR -> args.add("nullptr");
                case OUT_LONG -> outDecl(sb, args, "uint64 " + o + " = 0;", "&" + o);
                case OUT_INT -> outDecl(sb, args, "int " + o + " = 0;", "&" + o);
                case OUT_ANYID -> outDecl(sb, args, "anyID " + o + " = 0;", "&" + o);
                case OUT_UINT -> outDecl(sb, args, "unsigned int " + o + " = 0;", "&" + o);
                case OUT_SIZE -> outDecl(sb, args, "size_t " + o + " = 0;", "&" + o);
                case OUT_USHORT -> outDecl(sb, args, "unsigned short " + o + " = 0;", "&" + o);
                case OUT_FLOAT -> outDecl(sb, args, "float " + o + " = 0;", "&" + o);
                case OUT_DOUBLE -> outDecl(sb, args, "double " + o + " = 0;", "&" + o);
                case OUT_STRING, OUT_STRING_ARRAY, OUT_STRING_PAIR -> outDecl(sb, args, (p.kind() == Kind.OUT_STRING ? "char* " : "char** ") + o + " = nullptr;", "&" + o);
                case OUT_STRING_PAIR_ARRAY -> outDecl(sb, args, "char*** " + o + " = nullptr;", "&" + o);
                case OUT_BUFFER -> outDecl(sb, args, "std::vector<char> " + o + "(ts3jbridge::gen::kBufferSize, '\\0');", o + ".data()");
                case OUT_LONG_ARRAY -> outDecl(sb, args, "uint64* " + o + " = nullptr;", "&" + o);
                case OUT_ANYID_ARRAY -> outDecl(sb, args, "anyID* " + o + " = nullptr;", "&" + o);
                case RET_LONG -> {
                    // handled at the call
                }
            }
        }

        String call = "ts3jbridge::ts3()." + fn.name() + "(" + args + ")";
        String errorReturn = ret.equals("void") ? "return;" : (ret.startsWith("j") && ret.endsWith("Array") || ret.equals("jobjectArray") ? "return nullptr;" : "return 0;");
        boolean returnsLong = params.stream().anyMatch(p -> p.kind() == Kind.RET_LONG);
        if (fn.errorReturn()) {
            line(sb, "unsigned int err = " + call + ";");
            line(sb, "if (err != ERROR_ok) {");
            line(sb, "    ts3jbridge::gen::throwError(env, err, \"" + fn.name() + "\");");
            line(sb, "    " + errorReturn);
            line(sb, "}");
        } else if (returnsLong) {
            line(sb, "uint64 o" + (params.size() - 1) + " = " + call + ";");
        } else {
            line(sb, call + ";");
        }

        for (int i = 0; i < params.size(); i++) {
            P p = params.get(i);
            if (!p.kind().isOutput()) {
                continue;
            }
            String value = convertOut(p, "o" + i);
            if (multi) {
                line(sb, "ts3jbridge::gen::setHolder(env, h" + i + ", " + value + ");");
            } else {
                line(sb, "return " + value + ";");
            }
        }
        sb.append("}\n\n");
    }

    private static void outDecl(StringBuilder sb, StringJoiner args, String decl, String arg) {
        line(sb, decl);
        args.add(arg);
    }

    private static String convertOut(P p, String o) {
        return switch (p.kind()) {
            case OUT_LONG, RET_LONG -> "static_cast<jlong>(" + o + ")";
            case OUT_INT, OUT_ANYID, OUT_UINT, OUT_SIZE, OUT_USHORT -> "static_cast<jint>(" + o + ")";
            case OUT_FLOAT -> "static_cast<jfloat>(" + o + ")";
            case OUT_DOUBLE -> "static_cast<jdouble>(" + o + ")";
            case OUT_STRING -> "ts3jbridge::gen::takeString(env, " + o + ")";
            case OUT_BUFFER -> "ts3jbridge::jni::newBytes(env, " + o + ".data())";
            case OUT_LONG_ARRAY -> "ts3jbridge::gen::takeLongArrayZ(env, " + o + ")";
            case OUT_ANYID_ARRAY -> "ts3jbridge::gen::takeAnyIdArrayZ(env, " + o + ")";
            case OUT_STRING_ARRAY -> "ts3jbridge::gen::takeStringArrayZ(env, " + o + ")";
            case OUT_STRING_PAIR -> "ts3jbridge::gen::takeStringPair(env, " + o + ")";
            case OUT_STRING_PAIR_ARRAY -> "ts3jbridge::gen::takeStringPairArrayZ(env, " + o + ")";
            default -> throw new IllegalArgumentException(p.kind().name());
        };
    }

    private static void line(StringBuilder sb, String s) {
        sb.append("    ").append(s).append('\n');
    }

    // ---- Java -----------------------------------------------------------

    private static String apiReturnType(Fn fn) {
        return switch (fn.outputs().size()) {
            case 0 -> "void";
            case 1 -> apiType(fn.outputs().get(0));
            default -> fn.resultRecord();
        };
    }

    private static String apiParams(Fn fn) {
        StringJoiner j = new StringJoiner(", ");
        for (P p : fn.params()) {
            if (p.kind().isInput()) {
                j.add(apiType(p) + " " + p.name());
            }
        }
        return j.toString();
    }

    String apiInterfaceSource() {
        StringBuilder sb = new StringBuilder();
        sb.append("// ").append(Out.HEADER_NOTE).append("\n");
        sb.append("package ").append(EnumGenerator.PACKAGE).append(";\n\n");
        sb.append("""
                /**
                 * Every function the TeamSpeak 3 client offers to plugins ({@code struct TS3Functions}), 1:1.
                 *
                 * <p>Conventions:
                 * <ul>
                 *   <li>Functions returning a TeamSpeak error code throw {@link TeamSpeakException} instead.</li>
                 *   <li>C output pointers become the return value; several outputs become a {@code ...Result} record.</li>
                 *   <li>{@code uint64} values (connection, channel, database IDs) are Java {@code long}s; use
                 *       {@link Long#toUnsignedString(long)} to print them. {@code anyID} values are {@code int}s.</li>
                 *   <li>ID arrays are passed without the terminating 0; lengths and buffer sizes are filled in automatically.</li>
                 *   <li>{@code size_t flag} parameters take the {@link NativeEnum#value()} of a property enum,
                 *       e.g. {@code ClientProperties.NICKNAME.value()}.</li>
                 *   <li>{@code returnCode} parameters may be null.</li>
                 * </ul>
                 * Not available here: %s.
                 */
                public interface Ts3Functions {
                """.formatted(String.join(", ", SKIPPED.keySet().stream().sorted().toList())));
        for (Fn fn : functions) {
            sb.append("\n    /** {@code ").append(escapeDoc(fn.c().signature())).append("} */\n");
            sb.append("    ").append(apiReturnType(fn)).append(' ').append(fn.name()).append('(').append(apiParams(fn)).append(");\n");
        }
        for (Fn fn : functions) {
            if (fn.outputs().size() > 1) {
                StringJoiner fields = new StringJoiner(", ");
                for (P p : fn.outputs()) {
                    fields.add(apiType(p) + " " + p.name());
                }
                sb.append("\n    /** Outputs of {@link #").append(fn.name()).append("}. */\n");
                sb.append("    record ").append(fn.resultRecord()).append('(').append(fields).append(") {}\n");
            }
        }
        sb.append("}\n");
        return sb.toString();
    }

    String nativeFunctionsSource() {
        StringBuilder sb = new StringBuilder();
        sb.append("// ").append(Out.HEADER_NOTE).append("\n");
        sb.append("package com.github.ozanaaslan.ts3jbridge.runtime.internal;\n\n");
        sb.append("/** JNI natives bound by the plugin (native/generated/functions.gen.cpp). */\n");
        sb.append("final class NativeFunctions {\n\n    private NativeFunctions() {}\n");
        for (Fn fn : functions) {
            StringJoiner j = new StringJoiner(", ");
            List<P> params = fn.params();
            for (P p : params) {
                if (p.kind().isInput()) {
                    j.add(nativeType(p) + " " + p.name());
                }
            }
            if (fn.outputs().size() > 1) {
                for (P p : fn.outputs()) {
                    j.add(nativeType(p) + "[] " + p.name() + "Out");
                }
            }
            sb.append("\n    static native ").append(nativeReturnType(fn)).append(' ').append(fn.name()).append('(').append(j).append(");\n");
        }
        sb.append("}\n");
        return sb.toString();
    }

    String implSource() {
        StringBuilder sb = new StringBuilder();
        sb.append("// ").append(Out.HEADER_NOTE).append("\n");
        sb.append("package com.github.ozanaaslan.ts3jbridge.runtime.internal;\n\n");
        sb.append("import ").append(EnumGenerator.PACKAGE).append(".*;\n\n");
        sb.append("/** {@link Ts3Functions} on top of the JNI natives. */\n");
        sb.append("public final class Ts3FunctionsImpl implements Ts3Functions {\n");
        for (Fn fn : functions) {
            sb.append("\n    @Override\n");
            sb.append("    public ").append(apiReturnType(fn)).append(' ').append(fn.name()).append('(').append(apiParams(fn)).append(") {\n");
            List<String> sized = fn.params().stream().filter(P::sized).map(P::name).toList();
            if (sized.size() > 1) {
                sb.append("        Marshal.requireSameLength(\"").append(fn.name()).append("\", ").append(String.join(", ", sized)).append(");\n");
            }
            StringJoiner args = new StringJoiner(", ");
            for (P p : fn.params()) {
                if (p.kind().isInput()) {
                    args.add(switch (p.kind()) {
                        case STRING, STRING_ARRAY, STRING_ARRAY_MUT -> "Marshal.utf8(" + p.name() + ")";
                        case ENUM -> "Marshal.value(" + p.name() + ")";
                        case VECTOR -> "Marshal.vector(" + p.name() + ")";
                        default -> p.name();
                    });
                }
            }
            List<P> outs = fn.outputs();
            if (outs.size() > 1) {
                for (P p : outs) {
                    String holderType = nativeType(p);
                    String base = holderType.substring(0, holderType.indexOf('[') < 0 ? holderType.length() : holderType.indexOf('['));
                    String dims = holderType.substring(base.length());
                    sb.append("        ").append(holderType).append("[] ").append(p.name()).append("Out = new ").append(base).append("[1]").append(dims)
                            .append(";\n");
                    args.add(p.name() + "Out");
                }
                sb.append("        NativeFunctions.").append(fn.name()).append('(').append(args).append(");\n");
                StringJoiner values = new StringJoiner(", ");
                for (P p : outs) {
                    values.add(convertToApi(p, p.name() + "Out[0]"));
                }
                sb.append("        return new ").append(fn.resultRecord()).append('(').append(values).append(");\n");
            } else if (outs.size() == 1) {
                sb.append("        return ").append(convertToApi(outs.get(0), "NativeFunctions." + fn.name() + "(" + args + ")")).append(";\n");
            } else {
                sb.append("        NativeFunctions.").append(fn.name()).append('(').append(args).append(");\n");
            }
            sb.append("    }\n");
        }
        sb.append("}\n");
        return sb.toString();
    }

    private static String convertToApi(P p, String expr) {
        return switch (nativeType(p)) {
            case "byte[]" -> "Marshal.string(" + expr + ")";
            case "byte[][]" -> "Marshal.strings(" + expr + ")";
            case "byte[][][]" -> "Marshal.stringPairs(" + expr + ")";
            default -> expr;
        };
    }

    private static String escapeDoc(String s) {
        return s.replace("*/", "*&#47;").replace("@", "&#64;");
    }

    void generate(Path apiGenerated, Path runtimeGenerated, Path nativeGenerated, Out out) {
        out.write(apiGenerated.resolve(EnumGenerator.PACKAGE.replace('.', '/')).resolve("Ts3Functions.java"), apiInterfaceSource());
        Path internal = runtimeGenerated.resolve("com/github/ozanaaslan/ts3jbridge/runtime/internal");
        out.write(internal.resolve("NativeFunctions.java"), nativeFunctionsSource());
        out.write(internal.resolve("Ts3FunctionsImpl.java"), implSource());
        out.write(nativeGenerated.resolve("functions.gen.cpp"), nativeSource());
    }
}
