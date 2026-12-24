package com.github.ozanaaslan.ts3jbridge.js;

import com.github.ozanaaslan.ts3jbridge.api.log.Logger;
import com.github.ozanaaslan.ts3jbridge.api.module.ModuleContext;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Future;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.ScheduledThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.locks.ReentrantLock;
import org.mozilla.javascript.Callable;
import org.mozilla.javascript.Context;
import org.mozilla.javascript.ContextFactory;
import org.mozilla.javascript.Function;
import org.mozilla.javascript.RhinoException;
import org.mozilla.javascript.Script;
import org.mozilla.javascript.Scriptable;
import org.mozilla.javascript.ScriptableObject;
import org.mozilla.javascript.WrappedException;

/**
 * One script with its own global scope.
 *
 * <p>JavaScript has no threads, so only one thread runs the script at a time ({@link #lock}).
 * Handlers run one after the other on the script's own thread: a slow or endless handler never
 * blocks TeamSpeak, and is stopped after {@link #maxSeconds}.
 */
final class ScriptEngine {

    /** Not final for tests. */
    int maxSeconds = 10;
    private static final int LOCK_SECONDS = 2;
    /** For code TeamSpeak's UI is waiting for: how long to wait for a busy script, and how long it may run. */
    private static final int UI_LOCK_MS = 250;
    private static final int UI_SECONDS = 1;

    private final ModuleContext context;
    private final Logger logger;
    private final String fileName;
    private final ReentrantLock lock = new ReentrantLock();
    private final Factory factory = new Factory();
    private final Set<String> shownErrors = ConcurrentHashMap.newKeySet();
    private final ScheduledThreadPoolExecutor queue;
    private final ScriptHost host;
    private volatile Thread scriptThread;
    private volatile boolean stopped;
    private volatile long deadline;
    private Scriptable scope;

    ScriptEngine(ModuleContext context, String fileName) {
        this.context = context;
        this.logger = context.logger();
        this.fileName = fileName;
        this.host = new ScriptHost(context, this);
        ClassLoader loader = ScriptEngine.class.getClassLoader();
        this.queue = new ScheduledThreadPoolExecutor(1, r -> {
            Thread t = new Thread(r, "js:" + context.descriptor().id());
            t.setDaemon(true);
            t.setContextClassLoader(loader);
            scriptThread = t;
            return t;
        });
        queue.setRemoveOnCancelPolicy(true);
    }

    /** Runs the script file on the calling thread, so that its menus and hotkeys exist when this returns. */
    void start(String source) throws ScriptException {
        try {
            factory.call(cx -> {
                ScriptableObject global = cx.initStandardObjects();
                scope = global;
                Function api = (Function) cx.evaluateString(global, resource("api.js"), "api.js", 1, null);
                api.call(cx, global, global, new Object[] {Context.javaToJS(host, global), global});
                cx.evaluateString(global, source.startsWith("\uFEFF") ? source.substring(1) : source, fileName, 1, null);
                return null;
            });
        } catch (RuntimeException | Error e) {
            throw new ScriptException(describe(e));
        }
    }

    void stop() {
        if (stopped) {
            return;
        }
        for (Function f : host.stopHandlers()) {
            try {
                call(f);
            } catch (RuntimeException | Error e) {
                report(e);
            }
        }
        stopped = true;
        queue.shutdownNow();
        try {
            if (!queue.awaitTermination(LOCK_SECONDS, TimeUnit.SECONDS)) {
                logger.warn("The script is still busy and ends on its own");
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }

    /** Calls a handler soon, on the script's thread. */
    Future<Object> post(Function f, Object... args) {
        try {
            return queue.submit(() -> guarded(f, args));
        } catch (RejectedExecutionException e) {
            return java.util.concurrent.CompletableFuture.completedFuture(null); // the module is being stopped
        }
    }

    /** Calls a function on the script's thread and waits for its result; script errors are thrown. */
    Object await(Function f, Object... args) throws Exception {
        try {
            return queue.submit(() -> call(f, args)).get(maxSeconds + 5L, TimeUnit.SECONDS);
        } catch (java.util.concurrent.ExecutionException e) {
            throw new ScriptException(describe(e.getCause()));
        }
    }

    /** Runs something on the script's thread; exceptions are reported like those of handlers. */
    void post(Runnable action) {
        try {
            queue.execute(() -> {
                try {
                    action.run();
                } catch (RuntimeException | Error e) {
                    report(e);
                }
            });
        } catch (RejectedExecutionException e) {
            // the module is being stopped
        }
    }

    Future<?> schedule(Function f, double seconds, boolean repeat) {
        long ms = Math.max(repeat ? 50 : 0, Math.round(seconds * 1000));
        return repeat ? queue.scheduleWithFixedDelay(() -> guarded(f), ms, ms, TimeUnit.MILLISECONDS)
                : queue.schedule(() -> guarded(f), ms, TimeUnit.MILLISECONDS);
    }

    private Object guarded(Function f, Object... args) {
        try {
            return call(f, args);
        } catch (RuntimeException | Error e) {
            report(e);
            return null;
        }
    }

    /** Calls a handler on this thread, for callers that wait for its effect. Skipped if the script is busy. */
    void callNow(Function f, Object... args) {
        try {
            if (stopped || !lock.tryLock(UI_LOCK_MS, TimeUnit.MILLISECONDS)) {
                logger.warn("Handler skipped: the script is busy");
                return;
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return;
        }
        try {
            if (lock.getHoldCount() == 1) {
                deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(Math.min(UI_SECONDS, maxSeconds));
            }
            guarded(f, args);
        } finally {
            lock.unlock();
        }
    }

    /** Calls a script function on this thread and returns its (unwrapped) result; null for undefined. */
    Object call(Function f, Object... args) {
        return factory.call(cx -> {
            Object[] js = new Object[args.length];
            for (int i = 0; i < args.length; i++) {
                js[i] = cx.getWrapFactory().wrap(cx, scope, args[i], Object.class);
            }
            Object result = f.call(cx, scope, scope, js);
            return result == null || Context.getUndefinedValue().equals(result) ? null : Context.jsToJava(result, Object.class);
        });
    }

    /** Logs a handler's error and shows it in the chat, each message once so that a busy event cannot flood it. */
    void report(Throwable t) {
        if (stopped) {
            return;
        }
        String text = describe(t);
        logger.error("{}", text);
        if (shownErrors.size() < 20 && shownErrors.add(text)) {
            context.teamSpeak().printToCurrentTab("[color=red][b]" + context.descriptor().name() + ":[/b] " + text.replace("[", "\\[") + "[/color]");
        }
    }

    /** "message (file.js, line 12)", without Java class names where possible. */
    static String describe(Throwable t) {
        if (!(t instanceof RhinoException e)) {
            return t.getMessage() == null ? t.toString() : t.getMessage();
        }
        String text = e.details();
        if (e instanceof WrappedException w && w.getWrappedException() != null) {
            Throwable cause = w.getWrappedException();
            text = cause.getMessage() == null ? cause.getClass().getSimpleName() : cause.getMessage();
        }
        // The line in the user's file, also when the error was raised inside api.js.
        String source = e.sourceName();
        int line = e.lineNumber();
        if ("api.js".equals(source)) {
            for (var frame : e.getScriptStack()) {
                if (!"api.js".equals(frame.fileName)) {
                    source = frame.fileName;
                    line = frame.lineNumber;
                    break;
                }
            }
        }
        return text + (source == null ? "" : " (" + source + ", line " + line + ")");
    }

    private static String resource(String name) {
        try (InputStream in = ScriptEngine.class.getResourceAsStream(name)) {
            return new String(in.readAllBytes(), StandardCharsets.UTF_8);
        } catch (IOException e) {
            throw new java.io.UncheckedIOException(e);
        }
    }

    /** Not an Exception, so that a script cannot catch it. */
    private static final class Stopped extends Error {
        private static final long serialVersionUID = 1L;

        Stopped(String message) {
            super(message, null, false, false);
        }
    }

    private final class Factory extends ContextFactory {

        @Override
        protected Context makeContext() {
            Context cx = super.makeContext();
            cx.setLanguageVersion(Context.VERSION_ECMASCRIPT);
            cx.setInterpretedMode(true);
            cx.setInstructionObserverThreshold(50_000);
            cx.setMaximumInterpreterStackDepth(2_000);
            cx.setApplicationClassLoader(ScriptEngine.class.getClassLoader());
            cx.setWrapFactory(new ApiWrapFactory(ScriptEngine.this));
            return cx;
        }

        @Override
        protected void observeInstructionCount(Context cx, int instructions) {
            if (stopped) {
                throw new Stopped("The module was stopped");
            }
            if (System.nanoTime() - deadline > 0) {
                throw new Stopped("Stopped because it ran too long (endless loop?) in " + fileName);
            }
        }

        // Every way into the script passes here, also functions given to Java as callbacks.
        @Override
        protected Object doTopCall(Callable f, Context cx, Scriptable s, Scriptable self, Object[] args) {
            lockScript();
            try {
                return super.doTopCall(f, cx, s, self, args);
            } finally {
                lock.unlock();
            }
        }

        @Override
        protected Object doTopCall(Script script, Context cx, Scriptable s, Scriptable self) {
            lockScript();
            try {
                return super.doTopCall(script, cx, s, self);
            } finally {
                lock.unlock();
            }
        }

        private void lockScript() {
            if (Thread.currentThread() == scriptThread) {
                lock.lock();
            } else {
                // Possibly TeamSpeak's own thread: never let it hang on a busy script.
                try {
                    if (!lock.tryLock(LOCK_SECONDS, TimeUnit.SECONDS)) {
                        throw new IllegalStateException("The script is busy");
                    }
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                    throw new IllegalStateException("Interrupted");
                }
            }
            if (lock.getHoldCount() == 1) {
                deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(maxSeconds);
            }
        }
    }

    static List<String> words(String text) {
        String t = text.strip();
        return t.isEmpty() ? List.of() : List.of(t.split("\\s+"));
    }
}
