package com.github.ozanaaslan.ts3jbridge.codegen;

import java.util.Set;

final class Names {

    private static final Set<String> JAVA_KEYWORDS = Set.of("abstract", "assert", "boolean", "break", "byte", "case", "catch", "char", "class",
            "const", "continue", "default", "do", "double", "else", "enum", "extends", "final", "finally", "float", "for", "goto", "if",
            "implements", "import", "instanceof", "int", "interface", "long", "native", "new", "package", "private", "protected", "public",
            "return", "short", "static", "strictfp", "super", "switch", "synchronized", "this", "throw", "throws", "transient", "try", "void",
            "volatile", "while", "record", "var", "yield", "sealed", "permits");

    private Names() {}

    static String capitalize(String s) {
        return s.isEmpty() ? s : Character.toUpperCase(s.charAt(0)) + s.substring(1);
    }

    /** A legal Java identifier for a C parameter name. */
    static String javaIdent(String name) {
        return JAVA_KEYWORDS.contains(name) ? name + "_" : name;
    }

    /** onClientMoveEvent -> ClientMoveEvent, onAvatarUpdated -> AvatarUpdatedEvent. */
    static String eventClass(String callback) {
        String base = callback.startsWith("on") ? callback.substring(2) : callback;
        base = capitalize(base);
        if (base.endsWith("Event")) {
            base = base.substring(0, base.length() - "Event".length());
        }
        return base + "Event";
    }

    static String javaString(String s) {
        return "\"" + s.replace("\\", "\\\\").replace("\"", "\\\"") + "\"";
    }
}
