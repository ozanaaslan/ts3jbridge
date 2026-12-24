package com.github.ozanaaslan.ts3jbridge.js;

import com.github.ozanaaslan.ts3jbridge.api.client.Action;
import java.util.concurrent.CompletableFuture;
import org.mozilla.javascript.BaseFunction;
import org.mozilla.javascript.Context;
import org.mozilla.javascript.Function;
import org.mozilla.javascript.NativeObject;
import org.mozilla.javascript.ScriptRuntime;
import org.mozilla.javascript.Scriptable;
import org.mozilla.javascript.ScriptableObject;

/**
 * An {@link Action} in a script, used like a promise: {@code then(fn)} and {@code catch(fn)}. The Java
 * names {@code onDone} and {@code onError} work too. Handlers run on the script's thread.
 */
final class ActionObject extends NativeObject {

    private static final long serialVersionUID = 1L;

    private final transient Action<?> action;

    private interface Method {
        Object call(Context cx, Scriptable scope, Function f);
    }

    ActionObject(Context cx, Scriptable scope, ScriptEngine engine, Action<?> action) {
        this.action = action;
        ScriptRuntime.setBuiltinProtoAndParent(this, scope, org.mozilla.javascript.TopLevel.Builtins.Object);
        Method error = (c, s, f) -> {
            action.onError(e -> engine.post(f, e));
            return this;
        };
        method(scope, "then", (c, s, f) -> new ActionObject(c, scope, engine, next(engine, f)));
        method(scope, "onDone", (c, s, f) -> {
            action.onDone(v -> engine.post(f, new Object[] {v}));
            return this;
        });
        method(scope, "catch", error);
        method(scope, "onError", error);
    }

    Action<?> action() {
        return action;
    }

    /** The function's result, or that of the action it returns. */
    private Action<Object> next(ScriptEngine engine, Function f) {
        return action.then(v -> {
            CompletableFuture<Object> result = new CompletableFuture<>();
            engine.post(() -> {
                try {
                    result.complete(engine.call(f, new Object[] {v}));
                } catch (RuntimeException | Error e) {
                    result.completeExceptionally(e);
                    throw e; // reported like any other script error
                }
            });
            return Action.of("run the script", result);
        }).then(r -> r instanceof ActionObject inner ? inner.action.map(x -> (Object) x) : Action.completed(r));
    }

    private void method(Scriptable scope, String name, Method m) {
        ScriptableObject.putProperty(this, name, new BaseFunction(scope, ScriptableObject.getFunctionPrototype(scope)) {
            private static final long serialVersionUID = 1L;

            @Override
            public Object call(Context cx, Scriptable s, Scriptable self, Object[] args) {
                if (args.length == 0 || !(args[0] instanceof Function f)) {
                    throw ScriptRuntime.typeError(name + "(...) needs a function");
                }
                return m.call(cx, s, f);
            }
        });
    }
}
