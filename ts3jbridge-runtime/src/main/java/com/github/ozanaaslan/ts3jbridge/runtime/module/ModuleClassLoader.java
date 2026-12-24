package com.github.ozanaaslan.ts3jbridge.runtime.module;

import java.io.IOException;
import java.net.URL;
import java.net.URLClassLoader;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Enumeration;
import java.util.List;

/**
 * One class loader per module jar.
 *
 * <p>Lookup order: JDK (platform loader) -> {@code com.github.ozanaaslan.ts3jbridge.api.*} from
 * the runtime -> {@code io.qt.*} (QtJambi, shared with the client UI) -> the module's own jar -> its dependencies' jars. Runtime
 * internals are not visible, and two modules can bundle different versions
 * of the same library without conflicts.
 */
final class ModuleClassLoader extends URLClassLoader {

    static {
        registerAsParallelCapable();
    }

    private static final String API_PACKAGE = "com.github.ozanaaslan.ts3jbridge.api.";

    private static final String QT_PACKAGE = "io.qt.";

    private final ClassLoader apiLoader;
    private final ClassLoader qtLoader;
    private final List<ModuleClassLoader> dependencies;

    ModuleClassLoader(String moduleId, URL[] jars, ClassLoader apiLoader, ClassLoader qtLoader, List<ModuleClassLoader> dependencies) {
        super("module:" + moduleId, jars, ClassLoader.getPlatformClassLoader());
        this.apiLoader = apiLoader;
        this.qtLoader = qtLoader;
        this.dependencies = List.copyOf(dependencies);
    }

    @Override
    protected Class<?> loadClass(String name, boolean resolve) throws ClassNotFoundException {
        synchronized (getClassLoadingLock(name)) {
            Class<?> c = findLoadedClass(name);
            if (c == null) {
                if (name.startsWith(API_PACKAGE)) {
                    c = apiLoader.loadClass(name);
                } else if (qtLoader != null && name.startsWith(QT_PACKAGE)) {
                    c = qtLoader.loadClass(name);
                } else {
                    c = tryParent(name);
                    if (c == null) {
                        c = loadOwn(name);
                    }
                    if (c == null) {
                        for (ModuleClassLoader dep : dependencies) {
                            c = dep.loadOwn(name);
                            if (c != null) {
                                break;
                            }
                        }
                    }
                    if (c == null) {
                        throw new ClassNotFoundException(name);
                    }
                }
            }
            if (resolve) {
                resolveClass(c);
            }
            return c;
        }
    }

    private Class<?> tryParent(String name) {
        try {
            return getParent().loadClass(name);
        } catch (ClassNotFoundException e) {
            return null;
        }
    }

    /** A class from this module's own jar only, or null. */
    Class<?> loadOwn(String name) {
        synchronized (getClassLoadingLock(name)) {
            Class<?> c = findLoadedClass(name);
            if (c != null) {
                return c;
            }
            try {
                return findClass(name);
            } catch (ClassNotFoundException e) {
                return null;
            }
        }
    }

    @Override
    public URL getResource(String name) {
        URL url = super.getResource(name);
        if (url == null) {
            for (ModuleClassLoader dep : dependencies) {
                url = dep.findResource(name);
                if (url != null) {
                    break;
                }
            }
        }
        return url;
    }

    @Override
    public Enumeration<URL> getResources(String name) throws IOException {
        List<URL> all = new ArrayList<>(Collections.list(super.getResources(name)));
        for (ModuleClassLoader dep : dependencies) {
            all.addAll(Collections.list(dep.findResources(name)));
        }
        return Collections.enumeration(all);
    }
}
