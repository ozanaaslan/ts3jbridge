package com.github.ozanaaslan.ts3jbridge.api.ui;

import java.util.List;

/**
 * A signal, slot or invokable method.
 *
 * @param declaringClass class that declares it
 * @param kind           what it is
 * @param name           plain name, e.g. {@code "serverStatusChanged"}
 * @param signature      normalized signature, e.g. {@code "serverStatusChanged(uint64,int)"}
 * @param parameterTypes C++ type names
 * @param parameterNames names from the source (may be empty strings)
 * @param returnType     C++ return type ({@code "void"} if none)
 * @param access         "public", "protected" or "private"
 */
public record MethodInfo(String declaringClass, Kind kind, String name, String signature,
                         List<String> parameterTypes, List<String> parameterNames, String returnType, String access) {

    public enum Kind { SIGNAL, SLOT, METHOD, CONSTRUCTOR }

    /** Whether {@code nameOrSignature} names this method (plain name, or signature ignoring spaces). */
    public boolean matches(String nameOrSignature) {
        String s = nameOrSignature.replace(" ", "");
        return s.indexOf('(') < 0 ? name.equals(s) : signature.equals(s);
    }

    @Override
    public String toString() {
        StringBuilder sb = new StringBuilder(kind.name().toLowerCase()).append(' ');
        if (!"void".equals(returnType) && !returnType.isEmpty()) {
            sb.append(returnType).append(' ');
        }
        sb.append(name).append('(');
        for (int i = 0; i < parameterTypes.size(); i++) {
            if (i > 0) {
                sb.append(", ");
            }
            sb.append(parameterTypes.get(i));
            String n = i < parameterNames.size() ? parameterNames.get(i) : "";
            if (!n.isEmpty()) {
                sb.append(' ').append(n);
            }
        }
        return sb.append(')').append("  [").append(declaringClass).append(']').toString();
    }
}
