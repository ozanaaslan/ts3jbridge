package com.github.ozanaaslan.ts3jbridge.qt;

import com.github.ozanaaslan.ts3jbridge.api.log.Logger;
import java.lang.invoke.MethodHandle;
import java.lang.reflect.Array;
import java.lang.reflect.Method;
import java.util.Optional;

/**
 * Asks Windows for dark title bars. The way to call it is part of Java since 22; this is
 * compiled for 21, therefore the detour.
 */
final class TitleBars {

    private static final int DARK = 20; // DWMWA_USE_IMMERSIVE_DARK_MODE, since Windows 10 2004
    private static final int REDRAW = 0x37; // only the frame: no other size, place, order or focus

    private final MethodHandle set;
    private final MethodHandle place;
    private final Object value; // room for one int
    private final Method fill;

    private TitleBars(MethodHandle set, MethodHandle place, Object value, Method fill) {
        this.set = set;
        this.place = place;
        this.value = value;
        this.fill = fill;
    }

    /** @return null where that is not possible */
    static TitleBars find(Logger logger) {
        if (!System.getProperty("os.name", "").startsWith("Windows") || Runtime.version().feature() < 22) {
            return null;
        }
        try {
            String at = "java.lang.foreign.";
            Class<?> layout = Class.forName(at + "MemoryLayout");
            Class<?> values = Class.forName(at + "ValueLayout");
            Class<?> arenas = Class.forName(at + "Arena");
            Object number = values.getField("JAVA_INT").get(null);
            Object address = values.getField("ADDRESS").get(null);
            Object big = values.getField("JAVA_LONG").get(null);
            Object arena = arenas.getMethod("global").invoke(null);
            Object value = Class.forName(at + "SegmentAllocator").getMethod("allocate", layout).invoke(arena, number);
            Method fill = Class.forName(at + "MemorySegment").getMethod("fill", byte.class);
            return new TitleBars(function("dwmapi", "DwmSetWindowAttribute", arena, number, big, number, address, number),
                    function("user32", "SetWindowPos", arena, number, big, big, number, number, number, number, number), value, fill);
        } catch (ReflectiveOperationException | RuntimeException e) {
            logger.info("Title bars stay as they are: {}", e.toString());
            return null;
        }
    }

    private static MethodHandle function(String library, String name, Object arena, Object result, Object... arguments) throws ReflectiveOperationException {
        String at = "java.lang.foreign.";
        Class<?> layout = Class.forName(at + "MemoryLayout");
        Class<?> lookup = Class.forName(at + "SymbolLookup");
        Class<?> linker = Class.forName(at + "Linker");
        Class<?> descriptor = Class.forName(at + "FunctionDescriptor");
        Class<?> option = Class.forName(at + "Linker$Option");
        Object all = Array.newInstance(layout, arguments.length);
        for (int i = 0; i < arguments.length; i++) {
            Array.set(all, i, arguments[i]);
        }
        Object found = lookup.getMethod("libraryLookup", String.class, Class.forName(at + "Arena")).invoke(null, library, arena);
        Object symbol = ((Optional<?>) lookup.getMethod("find", String.class).invoke(found, name)).orElseThrow(() -> new NoSuchMethodException(name));
        Object kind = descriptor.getMethod("of", layout, all.getClass()).invoke(null, result, all);
        return (MethodHandle) linker.getMethod("downcallHandle", Class.forName(at + "MemorySegment"), descriptor, Array.newInstance(option, 0).getClass())
                .invoke(linker.getMethod("nativeLinker").invoke(null), symbol, kind, Array.newInstance(option, 0));
    }

    void dark(long window, boolean on) {
        try {
            fill.invoke(value, (byte) 0);
            if (on) {
                fill.invoke(value, (byte) 1); // anything but 0
            }
            set.invokeWithArguments(window, DARK, value, 4);
            place.invokeWithArguments(window, 0L, 0, 0, 0, 0, REDRAW);
        } catch (Throwable t) {
            throw new IllegalStateException("title bar", t);
        }
    }
}
