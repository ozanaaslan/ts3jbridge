package com.github.ozanaaslan.ts3jbridge.api.ui;

/**
 * A Qt property.
 *
 * @param declaringClass class that declares it
 * @param name           property name
 * @param type           C++ type name
 * @param readable       can be read
 * @param writable       can be written
 * @param notifySignal   signal emitted on change ({@code ""} if none)
 */
public record PropertyInfo(String declaringClass, String name, String type, boolean readable, boolean writable, String notifySignal) {

    @Override
    public String toString() {
        return "property " + type + ' ' + name + (writable ? "" : " (read-only)")
                + (notifySignal.isEmpty() ? "" : " notify " + notifySignal) + "  [" + declaringClass + ']';
    }
}
