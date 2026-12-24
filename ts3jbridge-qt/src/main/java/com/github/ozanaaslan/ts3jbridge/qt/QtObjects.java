package com.github.ozanaaslan.ts3jbridge.qt;

import com.github.ozanaaslan.ts3jbridge.api.event.Subscription;
import com.github.ozanaaslan.ts3jbridge.api.ui.ClassInfo;
import com.github.ozanaaslan.ts3jbridge.api.ui.ClientObject;
import com.github.ozanaaslan.ts3jbridge.api.ui.ClientObjects;
import com.github.ozanaaslan.ts3jbridge.api.ui.EventInterceptor;
import com.github.ozanaaslan.ts3jbridge.api.ui.ObjectNode;
import com.github.ozanaaslan.ts3jbridge.api.ui.SignalHandler;
import com.github.ozanaaslan.ts3jbridge.qt.QtUiProvider.Element;
import com.github.ozanaaslan.ts3jbridge.qt.QtUiProvider.Owner;
import io.qt.core.QCoreApplication;
import io.qt.core.QMetaObject;
import io.qt.core.QObject;
import io.qt.widgets.QApplication;
import io.qt.widgets.QMainWindow;
import io.qt.widgets.QWidget;
import java.util.ArrayList;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.Callable;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.Consumer;
import java.util.function.Function;

/** {@link ClientObjects} for one owner. */
final class QtObjects implements ClientObjects {

    /** Shortest pause between looks for objects created later (while class-wide signal subscriptions exist). */
    private static final int MIN_SCAN_INTERVAL_MS = 2000;
    /** Longest pause; slow scans stretch the pause so scanning stays under ~2% of the UI thread's time. */
    private static final int MAX_SCAN_INTERVAL_MS = 15000;

    /** Class chains of objects seen before (UI thread), so a scan only asks Qt about new objects. */
    private final Map<QObject, List<String>> knownClasses = new IdentityHashMap<>();
    private int scanCount;
    private long scanNanosTotal;
    private long slowestScanNanos;
    private int nextScanMs = MIN_SCAN_INTERVAL_MS;
    private long lastSummary = System.nanoTime();

    final QtUiProvider provider;
    final Owner owner;
    private final List<ClassSubscription> classSubscriptions = new CopyOnWriteArrayList<>();
    private boolean scanning; // UI thread
    private boolean watchingFocus; // UI thread

    QtObjects(QtUiProvider provider, Owner owner) {
        this.provider = provider;
        this.owner = owner;
    }

    // ---- running on the UI thread ------------------------------------------

    /** Runs {@code work} on the UI thread (inline if already there) and completes with its result. */
    <T> CompletableFuture<T> onUi(Callable<T> work) {
        CompletableFuture<T> result = new CompletableFuture<>();
        if (provider.onUiThread() && provider.ready()) {
            run(work, result);
            return result;
        }
        provider.submit(owner, new QtUiProvider.Op() {
            @Override
            public void apply(QMainWindow main) {
                run(work, result);
            }

            @Override
            public void fallback() {
                result.completeExceptionally(new IllegalStateException("The TeamSpeak UI is not available: " + provider.describe()));
            }
        });
        if (owner.removed) {
            result.completeExceptionally(new IllegalStateException("The module was stopped"));
        }
        return result;
    }

    private static <T> void run(Callable<T> work, CompletableFuture<T> result) {
        try {
            result.complete(work.call());
        } catch (Throwable t) {
            result.completeExceptionally(t);
        }
    }

    void addElement(Element e) {
        if (owner.removed) {
            e.dispose(false);
        } else {
            owner.elements.add(e);
        }
    }

    void forget(Element e) {
        owner.elements.remove(e);
    }

    // ---- lookups (UI thread) -------------------------------------------------

    /** UI thread: the application, every top-level widget and all their descendants, each once. */
    List<QObject> allObjects() {
        Set<QObject> seen = Collections.newSetFromMap(new IdentityHashMap<>());
        List<QObject> out = new ArrayList<>();
        for (QObject root : roots()) {
            if (seen.add(root)) {
                out.add(root);
            }
            for (QObject child : root.findChildren()) {
                if (child != null && seen.add(child)) {
                    out.add(child);
                }
            }
        }
        return out;
    }

    List<QObject> roots() {
        List<QObject> roots = new ArrayList<>();
        QCoreApplication app = provider.application();
        if (app != null) {
            roots.add(app);
        }
        for (QWidget w : QApplication.topLevelWidgets()) {
            if (w != null && w.parent() == null) {
                roots.add(w);
            }
        }
        return roots;
    }

    static boolean inherits(QObject o, String className) {
        for (QMetaObject mo = o.metaObject(); mo != null; mo = mo.superClass()) {
            if (mo.className().equals(className)) {
                return true;
            }
        }
        return false;
    }

    QtClientObject wrap(QObject o) {
        return o == null ? null : new QtClientObject(this, o);
    }

    // ---- ClientObjects -------------------------------------------------------

    @Override
    public CompletableFuture<List<ClientObject>> ofClass(String className) {
        return onUi(() -> {
            List<ClientObject> out = new ArrayList<>();
            for (QObject o : allObjects()) {
                if (inherits(o, className)) {
                    out.add(wrap(o));
                }
            }
            return out;
        });
    }

    @Override
    public CompletableFuture<List<ClientObject>> named(String objectName) {
        return onUi(() -> {
            List<ClientObject> out = new ArrayList<>();
            for (QObject o : allObjects()) {
                if (objectName.equals(o.objectName())) {
                    out.add(wrap(o));
                }
            }
            return out;
        });
    }

    @Override
    public CompletableFuture<ClientObject> application() {
        return onUi(() -> wrap(provider.application()));
    }

    @Override
    public CompletableFuture<ClientObject> mainWindow() {
        return onUi(() -> wrap(provider.main()));
    }

    @Override
    public CompletableFuture<ObjectNode> tree() {
        return onUi(() -> {
            Set<QObject> seen = Collections.newSetFromMap(new IdentityHashMap<>());
            List<ObjectNode> top = new ArrayList<>();
            for (QObject root : roots()) {
                if (seen.add(root)) {
                    top.add(node(root, seen, 0));
                }
            }
            // The application node is the root; top-level windows hang below it.
            ObjectNode appNode = top.get(0);
            List<ObjectNode> children = new ArrayList<>(appNode.children());
            children.addAll(top.subList(1, top.size()));
            return new ObjectNode(appNode.object(), List.copyOf(children));
        });
    }

    private ObjectNode node(QObject o, Set<QObject> seen, int depth) {
        List<ObjectNode> children = new ArrayList<>();
        if (depth < 64) {
            for (QObject c : o.children()) {
                if (c != null && seen.add(c)) {
                    children.add(node(c, seen, depth + 1));
                }
            }
        }
        return new ObjectNode(wrap(o), List.copyOf(children));
    }

    @Override
    public CompletableFuture<Optional<ClassInfo>> describeClass(String className) {
        return onUi(() -> {
            for (QObject o : allObjects()) {
                if (o.metaObject().className().equals(className)) {
                    return Optional.of(MetaInfo.of(o.metaObject()));
                }
            }
            for (QObject o : allObjects()) {
                for (QMetaObject mo = o.metaObject(); mo != null; mo = mo.superClass()) {
                    if (mo.className().equals(className)) {
                        return Optional.of(MetaInfo.of(mo));
                    }
                }
            }
            return Optional.<ClassInfo>empty();
        });
    }

    @Override
    public Subscription onSignal(String className, String signal, SignalHandler handler) {
        return watch(new ClassSubscription(className, signal, o -> Signals.connect(this, o, signal, handler)));
    }

    @Override
    public Subscription onObject(String className, Consumer<ClientObject> handler) {
        return watch(new ClassSubscription(className, "(object)", o -> {
            try {
                handler.accept(wrap(o));
            } catch (Throwable t) {
                owner.logger.error("onObject handler for {} failed", className, t);
            }
            return Signals.Link.NONE;
        }));
    }

    @Override
    public Subscription intercept(String className, String eventType, EventInterceptor handler) {
        return watch(new ClassSubscription(className, eventType, o -> Interceptor.install(this, o, eventType, handler)));
    }

    @Override
    public Subscription change(String className, String property, Object value) {
        return watch(new ClassSubscription(className, property, o -> Changes.apply(wrap(o), property, value)));
    }

    private Subscription watch(ClassSubscription sub) {
        String className = sub.className;
        String signal = sub.signal;
        classSubscriptions.add(sub);
        onUi(() -> {
            addElement(sub);
            scan(sub);
            scheduleScan();
            watchFocus();
            return null;
        }).exceptionally(t -> {
            owner.logger.warn("Could not watch {}.{}: {}", className, signal, t.toString());
            return null;
        });
        return () -> onUi(() -> {
            forget(sub);
            sub.dispose(false);
            return null;
        });
    }

    /** UI thread: a window that opens takes the focus, so look for new objects right then. */
    private void watchFocus() {
        if (watchingFocus) {
            return;
        }
        watchingFocus = true;
        try {
            Signals.Link link = Signals.connect(this, provider.application(), "focusWindowChanged", e -> scanAll());
            addElement(shuttingDown -> link.disconnect());
        } catch (RuntimeException e) {
            owner.logger.debug("New windows are only noticed by the periodic scan: {}", e.getMessage());
        }
    }

    private void scanAll() {
        if (owner.removed || classSubscriptions.isEmpty()) {
            return;
        }
        List<QObject> all = allObjects();
        refreshKnownClasses(all);
        for (ClassSubscription sub : classSubscriptions) {
            sub.scan(all);
        }
    }

    private void scheduleScan() {
        if (!scanning && !classSubscriptions.isEmpty()) {
            scanning = true;
            QtThread.later(nextScanMs, null, this::scanTick);
        }
    }

    private void scanTick() {
        scanning = false;
        if (owner.removed || classSubscriptions.isEmpty()) {
            knownClasses.clear();
            return;
        }
        long t0 = System.nanoTime();
        List<QObject> all = allObjects();
        long t1 = System.nanoTime();
        int fresh = refreshKnownClasses(all);
        for (ClassSubscription sub : classSubscriptions) {
            sub.scan(all);
        }
        long took = System.nanoTime() - t0;
        recordScan(all.size(), fresh, t1 - t0, took);
        long ms = took / 1_000_000;
        nextScanMs = (int) Math.max(MIN_SCAN_INTERVAL_MS, Math.min(MAX_SCAN_INTERVAL_MS, ms * 50));
        scheduleScan();
    }

    private void scan(ClassSubscription sub) {
        long t0 = System.nanoTime();
        List<QObject> all = allObjects();
        int fresh = refreshKnownClasses(all);
        sub.scan(all);
        if (scanCount == 0) {
            owner.logger.info("Object scan: {} objects ({} new) in {} ms", all.size(), fresh, (System.nanoTime() - t0) / 1_000_000);
        }
    }

    /** Forgets deleted objects and learns the class chain of new ones; returns how many were new. */
    private int refreshKnownClasses(List<QObject> all) {
        knownClasses.keySet().removeIf(QObject::isDisposed);
        int fresh = 0;
        for (QObject o : all) {
            if (!knownClasses.containsKey(o)) {
                knownClasses.put(o, MetaInfo.hierarchy(o.metaObject()));
                fresh++;
            }
        }
        return fresh;
    }

    private boolean inheritsKnown(QObject o, String className) {
        List<String> chain = knownClasses.get(o);
        return chain != null ? chain.contains(className) : inherits(o, className);
    }

    private void recordScan(int objects, int fresh, long walkNanos, long totalNanos) {
        scanCount++;
        scanNanosTotal += totalNanos;
        if (totalNanos > slowestScanNanos) {
            slowestScanNanos = totalNanos;
        }
        if (scanCount == 1 || totalNanos > 50_000_000L) {
            owner.logger.info("Object scan: {} objects ({} new) in {} ms (walk {} ms); next in {} ms",
                    objects, fresh, totalNanos / 1_000_000, walkNanos / 1_000_000, Math.max(MIN_SCAN_INTERVAL_MS, Math.min(MAX_SCAN_INTERVAL_MS, totalNanos / 1_000_000 * 50)));
        }
        long now = System.nanoTime();
        if (now - lastSummary > 60_000_000_000L) {
            lastSummary = now;
            owner.logger.info("Object scans: {} so far, average {} ms, slowest {} ms, {} objects",
                    scanCount, scanNanosTotal / scanCount / 1_000_000, slowestScanNanos / 1_000_000, objects);
        }
    }

    /** A signal watched on every object of a class. UI thread only, except construction. */
    private final class ClassSubscription implements Element {
        final String className;
        final String signal;
        final Function<QObject, Signals.Link> linker;
        final Map<QObject, Signals.Link> links = new IdentityHashMap<>();
        boolean disposed;
        boolean warned;

        ClassSubscription(String className, String signal, Function<QObject, Signals.Link> linker) {
            this.className = className;
            this.signal = signal;
            this.linker = linker;
        }

        void scan(List<QObject> all) {
            if (disposed) {
                return;
            }
            links.keySet().removeIf(QObject::isDisposed);
            for (QObject o : all) {
                if (!links.containsKey(o) && !o.isDisposed() && inheritsKnown(o, className)) {
                    try {
                        links.put(o, linker.apply(o));
                        owner.logger.debug("Watching {}.{} on {}", className, signal, o.metaObject().className());
                    } catch (RuntimeException e) {
                        links.put(o, Signals.Link.NONE); // do not retry every second
                        if (!warned) {
                            warned = true;
                            owner.logger.warn("Cannot watch {}.{}: {}", className, signal, e.getMessage());
                        }
                    }
                }
            }
        }

        @Override
        public void dispose(boolean shuttingDown) {
            disposed = true;
            classSubscriptions.remove(this);
            for (Signals.Link link : new LinkedHashSet<>(links.values())) {
                link.disconnect();
            }
            links.clear();
        }
    }
}
