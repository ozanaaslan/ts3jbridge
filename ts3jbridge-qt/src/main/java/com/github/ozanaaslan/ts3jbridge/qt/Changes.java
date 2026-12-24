package com.github.ozanaaslan.ts3jbridge.qt;

import io.qt.core.QObject;
import io.qt.widgets.QWidget;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * Property changes that are undone when their module stops. Several modules may change the same
 * property: the latest wins, and removing one uncovers the one before, finally the client's own
 * value. UI thread only.
 */
final class Changes {

    private static final class Slot {
        Object original;
        final List<Object[]> values = new ArrayList<>(); // one-element arrays: identity marks the change
    }

    private static final Map<QObject, Map<String, Slot>> SLOTS = new IdentityHashMap<>();

    private Changes() {}

    static Signals.Link apply(QtClientObject target, String property, Object value) {
        QObject o = target.live();
        SLOTS.keySet().removeIf(QObject::isDisposed);
        Object before = read(o, property);
        if (!target.write(property, value)) {
            throw new IllegalArgumentException("property '" + property + "' of " + target.className() + " cannot be set to " + value);
        }
        Slot slot = SLOTS.computeIfAbsent(o, k -> new HashMap<>()).computeIfAbsent(property, k -> new Slot());
        if (slot.values.isEmpty()) {
            slot.original = before;
        }
        Object[] mine = {read(o, property)}; // as Qt stored it, for comparing later
        slot.values.add(mine);
        return () -> undo(target, property, slot, mine);
    }

    private static void undo(QtClientObject target, String property, Slot slot, Object[] mine) {
        int index = indexOf(slot.values, mine);
        if (index < 0) {
            return;
        }
        boolean top = index == slot.values.size() - 1;
        slot.values.remove(index);
        QObject o = target.qobject;
        if (o.isDisposed()) {
            return;
        }
        // If the client has set a new value itself in the meantime, that one stays.
        if (top && Objects.equals(read(o, property), mine[0])) {
            target.write(property, slot.values.isEmpty() ? slot.original : slot.values.get(slot.values.size() - 1)[0]);
        }
        if (slot.values.isEmpty()) {
            Map<String, Slot> ofObject = SLOTS.get(o);
            if (ofObject != null) {
                ofObject.remove(property);
                if (ofObject.isEmpty()) {
                    SLOTS.remove(o);
                }
            }
        }
    }

    private static int indexOf(List<Object[]> values, Object[] mine) {
        for (int i = 0; i < values.size(); i++) {
            if (values.get(i) == mine) {
                return i;
            }
        }
        return -1;
    }

    private static Object read(QObject o, String property) {
        // "visible" is false while a parent is hidden; what a widget was told itself is isHidden().
        return property.equals("visible") && o instanceof QWidget w ? (Object) !w.isHidden() : QtClientObject.read(o, property);
    }
}
