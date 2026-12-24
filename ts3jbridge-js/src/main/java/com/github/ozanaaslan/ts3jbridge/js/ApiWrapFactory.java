package com.github.ozanaaslan.ts3jbridge.js;

import com.github.ozanaaslan.ts3jbridge.api.client.Action;
import com.github.ozanaaslan.ts3jbridge.api.client.ActionException;
import com.github.ozanaaslan.ts3jbridge.api.client.Ban;
import com.github.ozanaaslan.ts3jbridge.api.client.Channel;
import com.github.ozanaaslan.ts3jbridge.api.client.ChannelEdit;
import com.github.ozanaaslan.ts3jbridge.api.client.Client;
import com.github.ozanaaslan.ts3jbridge.api.client.Group;
import com.github.ozanaaslan.ts3jbridge.api.client.Permission;
import com.github.ozanaaslan.ts3jbridge.api.client.RemoteFile;
import com.github.ozanaaslan.ts3jbridge.api.client.Server;
import com.github.ozanaaslan.ts3jbridge.api.client.Servers;
import com.github.ozanaaslan.ts3jbridge.api.event.Event;
import com.github.ozanaaslan.ts3jbridge.api.event.Subscription;
import com.github.ozanaaslan.ts3jbridge.api.ui.ClassInfo;
import com.github.ozanaaslan.ts3jbridge.api.ui.ClientObject;
import com.github.ozanaaslan.ts3jbridge.api.ui.InterceptedEvent;
import com.github.ozanaaslan.ts3jbridge.api.ui.ItemRow;
import com.github.ozanaaslan.ts3jbridge.api.ui.MethodInfo;
import com.github.ozanaaslan.ts3jbridge.api.ui.ObjectNode;
import com.github.ozanaaslan.ts3jbridge.api.ui.PropertyInfo;
import com.github.ozanaaslan.ts3jbridge.api.ui.SignalEvent;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import org.mozilla.javascript.BaseFunction;
import org.mozilla.javascript.Context;
import org.mozilla.javascript.Function;
import org.mozilla.javascript.NativeJavaObject;
import org.mozilla.javascript.Scriptable;
import org.mozilla.javascript.ScriptableObject;
import org.mozilla.javascript.WrapFactory;
import org.mozilla.javascript.lc.type.TypeInfo;

/**
 * How Java values look to a script: strings, numbers and booleans are plain JavaScript values, lists
 * are arrays, an empty Optional is null, futures have {@code then(fn)}, and the values of ts3jbridge
 * objects are properties ({@code client.nickname} instead of {@code client.nickname()}).
 */
final class ApiWrapFactory extends WrapFactory {

    private static final List<Class<?>> WITH_PROPERTIES = List.of(Client.class, Channel.class, Server.class, Servers.class, Event.class,
            Group.class, Group.Member.class, Ban.class, Permission.class, RemoteFile.class, ActionException.class,
            ClientObject.class, SignalEvent.class, InterceptedEvent.class, ItemRow.class, ClassInfo.class, MethodInfo.class, PropertyInfo.class, ObjectNode.class);
    private static final Map<Class<?>, Map<String, Optional<Method>>> GETTERS = new ConcurrentHashMap<>();

    private final ScriptEngine engine;

    ApiWrapFactory(ScriptEngine engine) {
        this.engine = engine;
        setJavaPrimitiveWrap(false);
    }

    @Override
    public Object wrap(Context cx, Scriptable scope, Object value, Class<?> type) {
        return wrap(cx, scope, value, org.mozilla.javascript.lc.type.TypeInfoFactory.GLOBAL.create(type));
    }

    @Override
    public Object wrap(Context cx, Scriptable scope, Object value, TypeInfo type) {
        if (value instanceof Optional<?> o) {
            return o.isEmpty() ? null : wrap(cx, scope, o.get(), Object.class);
        }
        if (value instanceof List<?> list) {
            Object[] items = new Object[list.size()];
            for (int i = 0; i < items.length; i++) {
                items[i] = wrap(cx, scope, list.get(i), Object.class);
            }
            return cx.newArray(scope, items);
        }
        if (value instanceof Action<?> action) {
            return new ActionObject(cx, scope, engine, action);
        }
        if (value instanceof CompletableFuture<?> future) {
            return thenable(cx, scope, future);
        }
        if (value instanceof Subscription subscription) {
            Scriptable o = cx.newObject(scope);
            for (String name : List.of("stop", "unsubscribe")) {
                ScriptableObject.putProperty(o, name, new BaseFunction(scope, ScriptableObject.getFunctionPrototype(scope)) {
                    private static final long serialVersionUID = 1L;

                    @Override
                    public Object call(Context c, Scriptable s, Scriptable self, Object[] args) {
                        subscription.unsubscribe();
                        return Context.getUndefinedValue();
                    }
                });
            }
            return o;
        }
        return super.wrap(cx, scope, value, type);
    }

    @Override
    public Scriptable wrapAsJavaObject(Context cx, Scriptable scope, Object value, TypeInfo type) {
        for (Class<?> c : WITH_PROPERTIES) {
            if (c.isInstance(value)) {
                return new ApiObject(scope, value, type);
            }
        }
        return super.wrapAsJavaObject(cx, scope, value, type);
    }

    /** {@code then(fn)} calls the function on the script's thread; failures are reported like handler errors. */
    private Scriptable thenable(Context cx, Scriptable scope, CompletableFuture<?> future) {
        Scriptable o = cx.newObject(scope);
        ScriptableObject.putProperty(o, "then", new BaseFunction(scope, ScriptableObject.getFunctionPrototype(scope)) {
            private static final long serialVersionUID = 1L;

            @Override
            public Object call(Context c, Scriptable s, Scriptable self, Object[] args) {
                if (args.length == 0 || !(args[0] instanceof Function f)) {
                    throw org.mozilla.javascript.ScriptRuntime.typeError("then(...) needs a function");
                }
                future.whenComplete((v, error) -> {
                    if (error == null) {
                        engine.post(f, v);
                    } else {
                        engine.report(error.getCause() != null ? error.getCause() : error);
                    }
                });
                return self;
            }
        });
        return o;
    }

    private static Optional<Method> getter(Class<?> type, String name) {
        return GETTERS.computeIfAbsent(type, t -> new ConcurrentHashMap<>()).computeIfAbsent(name, n -> findGetter(type, n));
    }

    /** A value method without parameters; Java's own (toString, hashCode, getClass) and void ones stay methods. */
    private static Optional<Method> findGetter(Class<?> type, String name) {
        for (Method m : type.getMethods()) {
            if (m.getName().equals(name) && m.getParameterCount() == 0 && m.getReturnType() != void.class
                    && m.getReturnType() != Action.class && m.getReturnType() != ChannelEdit.class // these do something: join(), edit()
                    && !Modifier.isStatic(m.getModifiers()) && !isObjectMethod(name)) {
                // The class may be a hidden implementation: call through its public type.
                if (Modifier.isPublic(m.getDeclaringClass().getModifiers())) {
                    return Optional.of(m);
                }
                for (Class<?> c : WITH_PROPERTIES) {
                    if (c.isAssignableFrom(type)) {
                        try {
                            return Optional.of(c.getMethod(name));
                        } catch (NoSuchMethodException e) {
                            // declared by another public type
                        }
                    }
                }
            }
        }
        return Optional.empty();
    }

    private static boolean isObjectMethod(String name) {
        return name.equals("toString") || name.equals("hashCode") || name.equals("getClass");
    }

    private static final class ApiObject extends NativeJavaObject {
        private static final long serialVersionUID = 1L;

        ApiObject(Scriptable scope, Object value, TypeInfo type) {
            super(scope, value, type);
        }

        @Override
        public Object get(String name, Scriptable start) {
            Optional<Method> getter = getter(javaObject.getClass(), name);
            if (getter.isEmpty()) {
                return super.get(name, start);
            }
            Context cx = Context.getCurrentContext();
            try {
                Object value = getter.get().invoke(javaObject);
                return cx.getWrapFactory().wrap(cx, getParentScope(), value, Object.class);
            } catch (InvocationTargetException e) {
                throw Context.throwAsScriptRuntimeEx(e.getCause());
            } catch (IllegalAccessException e) {
                throw Context.throwAsScriptRuntimeEx(e);
            }
        }
    }
}
