package com.github.ozanaaslan.ts3jbridge.codegen;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Minimal parser for the declaration styles used in the TeamSpeak SDK
 * headers: the function pointer table, exported plugin functions and enums.
 */
final class CHeader {

    record Param(String type, String name) {
        @Override
        public String toString() {
            return type + " " + name;
        }
    }

    record Function(String returnType, String name, List<Param> params) {
        String signature() {
            StringBuilder sb = new StringBuilder(returnType).append(' ').append(name).append('(');
            for (int i = 0; i < params.size(); i++) {
                sb.append(i > 0 ? ", " : "").append(params.get(i));
            }
            return sb.append(')').toString();
        }

        Param param(String paramName) {
            return params.stream().filter(p -> p.name().equals(paramName)).findFirst().orElse(null);
        }
    }

    record EnumConstant(String name, long value) {}

    record CEnum(String name, String header, List<EnumConstant> constants) {}

    private static final Pattern TABLE_ENTRY = Pattern.compile("(.+?)\\(\\s*\\*\\s*(\\w+)\\s*\\)\\s*\\((.*)\\)\\s*", Pattern.DOTALL);
    private static final Pattern EXPORT = Pattern.compile("PLUGINS_EXPORTDLL\\s+(.+?)\\s*\\b(ts3plugin_\\w+)\\s*\\((.*)\\)\\s*", Pattern.DOTALL);
    private static final Pattern ENUM = Pattern.compile("enum\\s+(\\w+)\\s*\\{(.*?)\\}\\s*;", Pattern.DOTALL);
    private static final Pattern ENUM_ENTRY = Pattern.compile("(\\w+)\\s*(?:=\\s*(.+))?", Pattern.DOTALL);
    private static final Pattern PARAM = Pattern.compile("(.*?[\\s*])(\\w+)");

    private CHeader() {}

    static String read(Path file) throws IOException {
        return stripComments(Files.readString(file, StandardCharsets.UTF_8));
    }

    /** Removes comments and preprocessor lines. */
    static String stripComments(String text) {
        String noBlock = text.replaceAll("(?s)/\\*.*?\\*/", " ");
        StringBuilder out = new StringBuilder();
        for (String line : noBlock.split("\\R")) {
            int idx = line.indexOf("//");
            if (idx >= 0) {
                line = line.substring(0, idx);
            }
            if (line.trim().startsWith("#")) {
                continue;
            }
            out.append(line).append('\n');
        }
        return out.toString();
    }

    /** Entries of {@code struct TS3Functions { ... };}. */
    static List<Function> parseFunctionTable(String text) {
        int start = text.indexOf("struct TS3Functions");
        int open = text.indexOf('{', start);
        int close = text.indexOf("};", open);
        if (start < 0 || open < 0 || close < 0) {
            throw new IllegalStateException("struct TS3Functions not found");
        }
        List<Function> result = new ArrayList<>();
        for (String decl : text.substring(open + 1, close).split(";")) {
            if (decl.isBlank()) {
                continue;
            }
            Matcher m = TABLE_ENTRY.matcher(decl.trim());
            if (!m.matches()) {
                throw new IllegalStateException("Cannot parse TS3Functions entry: " + decl.trim());
            }
            result.add(new Function(normalizeType(m.group(1)), m.group(2), parseParams(m.group(3))));
        }
        return result;
    }

    /** {@code PLUGINS_EXPORTDLL <ret> ts3plugin_<name>(...)} declarations; names without the prefix. */
    static List<Function> parseExports(String text) {
        List<Function> result = new ArrayList<>();
        for (String decl : text.split(";")) {
            Matcher m = EXPORT.matcher(decl.trim());
            if (decl.contains("PLUGINS_EXPORTDLL") && m.find()) {
                String name = m.group(2).substring("ts3plugin_".length());
                result.add(new Function(normalizeType(m.group(1)), name, parseParams(m.group(3))));
            }
        }
        return result;
    }

    static List<Param> parseParams(String text) {
        String t = text.trim();
        if (t.isEmpty() || t.equals("void")) {
            return List.of();
        }
        List<Param> params = new ArrayList<>();
        for (String raw : t.split(",")) {
            String norm = normalizeType(raw);
            Matcher m = PARAM.matcher(norm);
            if (!m.matches()) {
                throw new IllegalStateException("Cannot parse parameter '" + raw.trim() + "'");
            }
            params.add(new Param(m.group(1).trim(), m.group(2)));
        }
        return params;
    }

    /** "const  char *" -> "const char*", "char * * x" -> "char** x". */
    static String normalizeType(String type) {
        return type.trim().replaceAll("\\s+", " ").replaceAll("\\s*\\*", "*").replaceAll("\\*(?=\\w)", "* ");
    }

    /**
     * Parses all enums of the given headers in order. Values may reference
     * constants of earlier enums (e.g. {@code CLIENT_DUMMY_4 = CLIENT_ENDMARKER}).
     */
    static List<CEnum> parseEnums(Map<String, String> headers) {
        Map<String, Long> symbols = new LinkedHashMap<>();
        List<CEnum> enums = new ArrayList<>();
        for (var header : headers.entrySet()) {
            Matcher m = ENUM.matcher(header.getValue());
            while (m.find()) {
                List<EnumConstant> constants = new ArrayList<>();
                long next = 0;
                for (String entry : m.group(2).split(",")) {
                    if (entry.isBlank()) {
                        continue;
                    }
                    Matcher e = ENUM_ENTRY.matcher(entry.trim());
                    if (!e.matches()) {
                        throw new IllegalStateException("Cannot parse enum entry '" + entry.trim() + "' in " + m.group(1));
                    }
                    long value = e.group(2) == null ? next : new Expr(e.group(2), symbols).evaluate();
                    constants.add(new EnumConstant(e.group(1), value));
                    symbols.put(e.group(1), value);
                    next = value + 1;
                }
                enums.add(new CEnum(m.group(1), header.getKey(), constants));
            }
        }
        return enums;
    }

    /** Integer constant expressions: numbers, symbols, parentheses, + - | << >>. */
    private static final class Expr {
        private final String s;
        private final Map<String, Long> symbols;
        private int pos;

        Expr(String s, Map<String, Long> symbols) {
            this.s = s.trim();
            this.symbols = symbols;
        }

        long evaluate() {
            long v = or();
            skip();
            if (pos != s.length()) {
                throw new IllegalStateException("Cannot evaluate '" + s + "'");
            }
            return v;
        }

        private long or() {
            long v = shift();
            while (eat("|")) {
                v |= shift();
            }
            return v;
        }

        private long shift() {
            long v = additive();
            while (true) {
                if (eat("<<")) {
                    v <<= additive();
                } else if (eat(">>")) {
                    v >>= additive();
                } else {
                    return v;
                }
            }
        }

        private long additive() {
            long v = unary();
            while (true) {
                if (eat("+")) {
                    v += unary();
                } else if (eat("-")) {
                    v -= unary();
                } else {
                    return v;
                }
            }
        }

        private long unary() {
            skip();
            if (eat("-")) {
                return -unary();
            }
            if (eat("(")) {
                long v = or();
                if (!eat(")")) {
                    throw new IllegalStateException("Missing ')' in '" + s + "'");
                }
                return v;
            }
            int start = pos;
            while (pos < s.length() && (Character.isLetterOrDigit(s.charAt(pos)) || s.charAt(pos) == '_')) {
                pos++;
            }
            String token = s.substring(start, pos);
            if (token.isEmpty()) {
                throw new IllegalStateException("Cannot evaluate '" + s + "'");
            }
            if (Character.isDigit(token.charAt(0))) {
                String digits = token.replaceAll("(?i)[ul]+$", "");
                return digits.startsWith("0x") || digits.startsWith("0X") ? Long.parseUnsignedLong(digits.substring(2), 16) : Long.parseLong(digits);
            }
            Long v = symbols.get(token);
            if (v == null) {
                throw new IllegalStateException("Unknown symbol '" + token + "' in '" + s + "'");
            }
            return v;
        }

        private boolean eat(String token) {
            skip();
            if (s.startsWith(token, pos)) {
                pos += token.length();
                return true;
            }
            return false;
        }

        private void skip() {
            while (pos < s.length() && Character.isWhitespace(s.charAt(pos))) {
                pos++;
            }
        }
    }
}
