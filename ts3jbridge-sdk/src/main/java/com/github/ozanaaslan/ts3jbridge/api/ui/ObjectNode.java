package com.github.ozanaaslan.ts3jbridge.api.ui;

import java.util.List;

/** One object in a {@link ClientObjects#tree()} snapshot, with its children at that moment. */
public record ObjectNode(ClientObject object, List<ObjectNode> children) {

    /** {@code ClassName "objectName"}, for display. */
    public String label() {
        String name = object.objectName();
        return name.isEmpty() ? object.className() : object.className() + " \"" + name + '"';
    }
}
