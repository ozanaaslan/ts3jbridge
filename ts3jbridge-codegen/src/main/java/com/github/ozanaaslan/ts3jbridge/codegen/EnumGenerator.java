package com.github.ozanaaslan.ts3jbridge.codegen;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * SDK enums -> Java enums implementing {@code NativeEnum}. Error code enums
 * become int constants in {@code Ts3Errors} instead, because error codes
 * travel as plain numbers.
 */
final class EnumGenerator {

    static final String PACKAGE = "com.github.ozanaaslan.ts3jbridge.api.sdk";

    private EnumGenerator() {}

    static boolean isErrorEnum(CHeader.CEnum e) {
        return e.name().equals("Ts3ErrorType") || e.name().equals("Ts3RareErrorType");
    }

    static void generate(List<CHeader.CEnum> enums, Path apiGenerated, Out out) {
        Path dir = apiGenerated.resolve(PACKAGE.replace('.', '/'));
        List<CHeader.EnumConstant> errors = new ArrayList<>();
        for (CHeader.CEnum e : enums) {
            if (isErrorEnum(e)) {
                errors.addAll(e.constants());
            } else {
                out.write(dir.resolve(e.name() + ".java"), enumSource(e));
            }
        }
        out.write(dir.resolve("Ts3Errors.java"), errorsSource(errors));
    }

    /** Java constant names: the common prefix is removed when that stays unambiguous (STATUS_CONNECTED -> CONNECTED). */
    static List<String> javaConstantNames(CHeader.CEnum e) {
        List<String> names = e.constants().stream().map(CHeader.EnumConstant::name).toList();
        if (names.size() >= 2) {
            String prefix = names.get(0);
            for (String n : names) {
                int i = 0;
                while (i < prefix.length() && i < n.length() && prefix.charAt(i) == n.charAt(i)) {
                    i++;
                }
                prefix = prefix.substring(0, i);
            }
            int cut = prefix.lastIndexOf('_') + 1;
            if (cut > 0) {
                List<String> stripped = names.stream().map(n -> n.substring(cut)).toList();
                Set<String> seen = new HashSet<>();
                boolean ok = stripped.stream().allMatch(n -> !n.isEmpty() && Character.isJavaIdentifierStart(n.charAt(0)) && seen.add(n));
                if (ok) {
                    names = stripped;
                }
            }
        }
        return names.stream().map(Names::javaIdent).toList();
    }

    private static String enumSource(CHeader.CEnum e) {
        List<String> javaNames = javaConstantNames(e);
        StringBuilder sb = new StringBuilder();
        sb.append("// ").append(Out.HEADER_NOTE).append("\n");
        sb.append("package ").append(PACKAGE).append(";\n\n");
        sb.append("import java.util.HashMap;\nimport java.util.Map;\n\n");
        sb.append("/** {@code enum ").append(e.name()).append("} from {@code ").append(e.header()).append("}. */\n");
        sb.append("public enum ").append(e.name()).append(" implements NativeEnum {\n");
        for (int i = 0; i < e.constants().size(); i++) {
            CHeader.EnumConstant c = e.constants().get(i);
            if (c.value() < Integer.MIN_VALUE || c.value() > 0xFFFFFFFFL) {
                throw new IllegalStateException(c.name() + " does not fit into 32 bits");
            }
            sb.append("    /** {@code ").append(c.name()).append(" = ").append(c.value()).append("} */\n");
            sb.append("    ").append(javaNames.get(i)).append('(').append((int) c.value()).append(", ").append(Names.javaString(c.name()))
                    .append(')').append(i == e.constants().size() - 1 ? ";\n" : ",\n");
        }
        sb.append("""

                    private static final Map<Integer, %1$s> BY_VALUE = new HashMap<>();

                    static {
                        for (%1$s v : values()) {
                            BY_VALUE.putIfAbsent(v.value, v);
                        }
                    }

                    private final int value;
                    private final String cName;

                    %1$s(int value, String cName) {
                        this.value = value;
                        this.cName = cName;
                    }

                    @Override
                    public int value() {
                        return value;
                    }

                    @Override
                    public String cName() {
                        return cName;
                    }

                    /** The constant with this native value (the first one for aliases), or null if unknown. */
                    public static %1$s fromNative(int value) {
                        return BY_VALUE.get(value);
                    }
                }
                """.formatted(e.name()));
        return sb.toString();
    }

    private static String errorsSource(List<CHeader.EnumConstant> errors) {
        StringBuilder sb = new StringBuilder();
        sb.append("// ").append(Out.HEADER_NOTE).append("\n");
        sb.append("package ").append(PACKAGE).append(";\n\n");
        sb.append("import java.util.HashMap;\nimport java.util.Map;\n\n");
        sb.append("/** TeamSpeak error codes ({@code public_errors.h} and {@code public_errors_rare.h}). */\n");
        sb.append("public final class Ts3Errors {\n\n");
        for (CHeader.EnumConstant c : errors) {
            sb.append("    public static final int ").append(c.name()).append(" = 0x").append(String.format("%04x", c.value())).append(";\n");
        }
        sb.append("\n    private static final Map<Integer, String> NAMES = new HashMap<>();\n\n    static {\n");
        for (CHeader.EnumConstant c : errors) {
            sb.append("        NAMES.putIfAbsent(").append(c.name()).append(", ").append(Names.javaString(c.name())).append(");\n");
        }
        sb.append("""
                    }

                    private Ts3Errors() {}

                    /** The SDK name of an error code, e.g. {@code ERROR_client_invalid_id}, or {@code ERROR_0x....} if unknown. */
                    public static String name(int code) {
                        String name = NAMES.get(code);
                        return name != null ? name : String.format("ERROR_0x%04x", code);
                    }
                }
                """);
        return sb.toString();
    }
}
