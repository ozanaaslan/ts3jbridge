package com.github.ozanaaslan.ts3jbridge.api.client;

import com.github.ozanaaslan.ts3jbridge.api.event.EventBus;
import com.github.ozanaaslan.ts3jbridge.api.event.EventPriority;
import com.github.ozanaaslan.ts3jbridge.api.event.Subscription;
import com.github.ozanaaslan.ts3jbridge.api.event.connection.ConnectionEvent;
import com.github.ozanaaslan.ts3jbridge.api.event.sdk.ConnectStatusChangeEvent;
import com.github.ozanaaslan.ts3jbridge.api.event.sdk.FileTransferStatusEvent;
import com.github.ozanaaslan.ts3jbridge.api.event.sdk.PermissionListEvent;
import com.github.ozanaaslan.ts3jbridge.api.event.sdk.PermissionListFinishedEvent;
import com.github.ozanaaslan.ts3jbridge.api.event.sdk.ServerErrorEvent;
import com.github.ozanaaslan.ts3jbridge.api.event.sdk.ServerPermissionErrorEvent;
import com.github.ozanaaslan.ts3jbridge.api.log.Logger;
import com.github.ozanaaslan.ts3jbridge.api.sdk.ConnectStatus;
import com.github.ozanaaslan.ts3jbridge.api.sdk.TeamSpeakException;
import com.github.ozanaaslan.ts3jbridge.api.sdk.Ts3Errors;
import com.github.ozanaaslan.ts3jbridge.api.sdk.Ts3Functions;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Queue;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.function.Predicate;
import java.util.function.Supplier;
import java.util.function.ToIntFunction;

/**
 * Matches requests with the server's answers. Every request gets a return code; the server's
 * {@link ServerErrorEvent} (also sent for success) carries it back.
 */
final class Requests {

    /** Without events: a request that could be sent counts as done, lists are empty. */
    static final Requests UNCONFIRMED = new Requests(null, null, () -> "", null);

    private static final int TIMEOUT_SECONDS = 15;
    private static final String PERMISSION_NAMES = "list permissions";

    private record Pending(long connection, Action<?> action, Runnable onOk) {}

    private final Ts3Functions sdk;
    private final EventBus events;
    private final Supplier<String> pluginId;
    private final Logger logger;
    private final Map<String, Pending> pending = new ConcurrentHashMap<>();
    /** List answers carry no return code, so only one list of a kind runs at a time. */
    private final Map<String, Queue<Runnable>> queues = new HashMap<>(); // guarded by itself
    private final Map<Long, Map<Integer, String>> permissionNames = new ConcurrentHashMap<>();

    Requests(Ts3Functions sdk, EventBus events, Supplier<String> pluginId, Logger logger) {
        this.sdk = sdk;
        this.events = events;
        this.pluginId = pluginId;
        this.logger = logger;
        if (events != null) {
            // First in line, so that other handlers already see whether the error was dealt with.
            events.subscribe(ServerErrorEvent.class, EventPriority.LOWEST, false,
                    e -> e.setCancelled(answer(e.connectionId(), e.returnCode(), e.error(), e.errorMessage(), 0) || e.isCancelled()));
            events.subscribe(ServerPermissionErrorEvent.class, EventPriority.LOWEST, false,
                    e -> e.setCancelled(answer(e.connectionId(), e.returnCode(), e.error(), e.errorMessage(), e.failedPermissionID()) || e.isCancelled()));
            events.subscribe(ConnectStatusChangeEvent.class, EventPriority.LOWEST, false, e -> {
                if (e.newStatus() == ConnectStatus.DISCONNECTED) {
                    permissionNames.remove(e.connectionId());
                    for (Pending p : List.copyOf(pending.values())) {
                        if (p.connection == e.connectionId()) {
                            p.action.fail(new ActionException("finish", "the connection was closed"));
                        }
                    }
                }
            });
        }
    }

    String pluginId() {
        return pluginId.get();
    }

    /** Something with no result but "worked" or "did not work". */
    Action<Void> run(Server server, String what, Consumer<String> call) {
        Action<Void> action = new Action<>(what, logger);
        start(server.id(), what, action, () -> action.complete(null), call, true);
        return action;
    }

    /** Something only this client does: there is no answer to wait for. */
    Action<Void> local(String what, Runnable call) {
        Action<Void> action = new Action<>(what, logger);
        try {
            call.run();
            action.complete(null);
        } catch (RuntimeException e) {
            action.fail(ActionException.from(what, e));
        }
        return action;
    }

    /**
     * Something answered by a row of events. {@code finished} is the event after the last row, null if
     * there is none (then the return code ends the list), or the same as {@code item} for a single row.
     */
    <E extends ConnectionEvent, F extends ConnectionEvent, T> Action<List<T>> list(Server server, String what, Class<E> item, Predicate<E> belongs,
                                                                                  Function<E, T> read, Class<F> finished, Consumer<String> call) {
        Action<List<T>> action = new Action<>(what, logger);
        if (events == null) {
            start(server.id(), what, action, () -> action.complete(List.of()), call, true);
            return action;
        }
        String queue = server.id() + " " + item.getName();
        enqueue(queue, () -> {
            List<T> rows = Collections.synchronizedList(new ArrayList<>());
            List<Subscription> subscriptions = new CopyOnWriteArrayList<>();
            Runnable finish = () -> {
                synchronized (rows) {
                    action.complete(List.copyOf(rows));
                }
            };
            subscriptions.add(events.subscribe(item, e -> {
                if (e.connectionId() == server.id() && belongs.test(e)) {
                    rows.add(read.apply(e));
                    if (item.equals(finished)) {
                        finish.run();
                    }
                }
            }));
            if (finished != null && !item.equals(finished)) {
                subscriptions.add(events.subscribe(finished, e -> {
                    if (e.connectionId() == server.id()) {
                        finish.run();
                    }
                }));
            }
            action.whenSettled(() -> {
                subscriptions.forEach(Subscription::unsubscribe);
                next(queue);
            });
            // The rows may still be on their way when the request itself is confirmed.
            start(server.id(), what, action, finished == null ? finish : () -> later(1, finish), call, true);
        });
        return action;
    }

    /** A file transfer; {@code call} returns its ID. Done when the file is complete. */
    Action<Void> transfer(Server server, String what, ToIntFunction<String> call) {
        Action<Void> action = new Action<>(what, logger);
        if (events == null) {
            start(server.id(), what, action, () -> action.complete(null), call::applyAsInt, false);
            return action;
        }
        List<FileTransferStatusEvent> early = new ArrayList<>();
        int[] transfer = {-1};
        Consumer<FileTransferStatusEvent> check = e -> {
            if (e.transferID() != transfer[0] || e.status() == Ts3Errors.ERROR_ok) {
                return;
            }
            if (e.status() == Ts3Errors.ERROR_file_transfer_complete) {
                action.complete(null);
            } else {
                action.fail(new ActionException(what, e.statusMessage(), e.status(), ""));
            }
        };
        Subscription subscription = events.subscribe(FileTransferStatusEvent.class, e -> {
            synchronized (early) {
                if (transfer[0] < 0) {
                    early.add(e); // so quick that the ID is not known yet
                    return;
                }
            }
            check.accept(e);
        });
        action.whenSettled(subscription::unsubscribe);
        start(server.id(), what, action, () -> {}, code -> {
            int id = call.applyAsInt(code);
            List<FileTransferStatusEvent> seen;
            synchronized (early) {
                transfer[0] = id;
                seen = List.copyOf(early);
            }
            seen.forEach(check);
        }, false);
        return action;
    }

    /** Names of all permissions by ID; asked once per connection. */
    Action<Map<Integer, String>> permissionNames(Server server) {
        Map<Integer, String> known = permissionNames.get(server.id());
        if (known != null) {
            return Action.completed(known);
        }
        return list(server, PERMISSION_NAMES, PermissionListEvent.class, e -> true, e -> Map.entry(e.permissionID(), e.permissionName()),
                PermissionListFinishedEvent.class, code -> sdk.requestPermissionList(server.id(), code)).map(rows -> {
                    Map<Integer, String> names = new HashMap<>();
                    rows.forEach(r -> names.put(r.getKey(), r.getValue()));
                    if (!names.isEmpty()) {
                        permissionNames.put(server.id(), names);
                    }
                    return names;
                });
    }

    // --- internals ---------------------------------------------------------------------------

    private void start(long connection, String what, Action<?> action, Runnable onOk, Consumer<String> call, boolean timeout) {
        String plugin = events == null ? null : pluginId.get();
        String code = null;
        try {
            code = plugin == null ? null : sdk.createReturnCode(plugin);
            if (code != null && !code.isEmpty()) {
                String key = code;
                pending.put(key, new Pending(connection, action, onOk));
                // Kept a little longer: one failure can be reported by two events.
                action.whenSettled(() -> later(5, () -> pending.remove(key)));
                if (timeout) {
                    later(TIMEOUT_SECONDS, () -> action.fail(new ActionException(what, "the server did not answer")));
                }
            }
            call.accept(code);
        } catch (TeamSpeakException e) {
            if (isOk(e.errorCode())) {
                onOk.run(); // nothing to change, so nothing was sent
            } else {
                action.fail(ActionException.from(what, e));
            }
            return;
        } catch (RuntimeException e) {
            action.fail(ActionException.from(what, e));
            return;
        }
        if (code == null || code.isEmpty()) {
            onOk.run(); // no way to learn the answer
        }
    }

    /** @return whether TeamSpeak should not show it */
    private boolean answer(long connection, String returnCode, int error, String message, int permissionId) {
        Pending p = returnCode == null || returnCode.isEmpty() ? null : pending.get(returnCode);
        if (p == null) {
            return false;
        }
        boolean hide = p.action.isHandled();
        if (isOk(error) || error == Ts3Errors.ERROR_database_empty_result) {
            p.onOk.run();
            return true;
        }
        String what = p.action.what();
        if (permissionId == 0 || p.action.isFinished()) {
            p.action.fail(new ActionException(what, message, error, ""));
        } else if (permissionNames.containsKey(connection) || what.equals(PERMISSION_NAMES)) {
            p.action.fail(new ActionException(what, message, error, permissionNames.getOrDefault(connection, Map.of()).getOrDefault(permissionId, "")));
        } else {
            permissionNames(new Server(sdk, this, connection))
                    .onDone(names -> p.action.fail(new ActionException(what, message, error, names.getOrDefault(permissionId, ""))))
                    .onError(e -> p.action.fail(new ActionException(what, message, error, "")));
        }
        return hide;
    }

    private static boolean isOk(int error) {
        return error == Ts3Errors.ERROR_ok || error == Ts3Errors.ERROR_ok_no_update;
    }

    private static void later(int seconds, Runnable r) {
        CompletableFuture.delayedExecutor(seconds, TimeUnit.SECONDS).execute(r);
    }

    private void enqueue(String queue, Runnable job) {
        synchronized (queues) {
            Queue<Runnable> waiting = queues.get(queue);
            if (waiting != null) {
                waiting.add(job);
                return;
            }
            queues.put(queue, new ArrayDeque<>());
        }
        job.run();
    }

    private void next(String queue) {
        Runnable job;
        synchronized (queues) {
            job = queues.get(queue).poll();
            if (job == null) {
                queues.remove(queue);
            }
        }
        if (job != null) {
            job.run();
        }
    }
}
