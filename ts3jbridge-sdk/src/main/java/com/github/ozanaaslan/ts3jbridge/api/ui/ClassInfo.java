package com.github.ozanaaslan.ts3jbridge.api.ui;

import java.util.List;
import java.util.Optional;

/**
 * What Qt knows about a class of the client.
 *
 * @param className  most derived class
 * @param hierarchy  the class and its base classes, most derived first
 * @param methods    signals, slots and invokable methods, own and inherited
 * @param properties properties, own and inherited
 */
public record ClassInfo(String className, List<String> hierarchy, List<MethodInfo> methods, List<PropertyInfo> properties) {

    public List<MethodInfo> signals() {
        return methods.stream().filter(m -> m.kind() == MethodInfo.Kind.SIGNAL).toList();
    }

    public List<MethodInfo> slots() {
        return methods.stream().filter(m -> m.kind() == MethodInfo.Kind.SLOT).toList();
    }

    /** Methods declared by {@code className} itself, not by Qt's base classes. */
    public List<MethodInfo> ownMethods() {
        return methods.stream().filter(m -> m.declaringClass().equals(className)).toList();
    }

    public Optional<MethodInfo> method(String nameOrSignature) {
        return methods.stream().filter(m -> m.matches(nameOrSignature)).findFirst();
    }

    public Optional<PropertyInfo> property(String name) {
        return properties.stream().filter(p -> p.name().equals(name)).findFirst();
    }

    /** Several lines: hierarchy, then each method and property. */
    public String toText() {
        StringBuilder sb = new StringBuilder(String.join(" : ", hierarchy)).append('\n');
        for (MethodInfo m : methods) {
            sb.append("  ").append(m).append('\n');
        }
        for (PropertyInfo p : properties) {
            sb.append("  ").append(p).append('\n');
        }
        return sb.toString();
    }
}
