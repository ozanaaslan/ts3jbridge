package com.github.ozanaaslan.ts3jbridge.api.client;

import com.github.ozanaaslan.ts3jbridge.api.log.Logger;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;
import java.util.function.Function;

/**
 * Something the server was asked to do, and later its answer. Ignore it, or react to it:
 *
 * <pre>{@code
 * client.kickFromServer("Bye")
 *       .onDone(x -> show("Kicked"))
 *       .onError(e -> show("Not possible: " + e.reason()));
 * }</pre>
 *
 * <p>If nobody handles an error, TeamSpeak shows it as usual. Handlers normally run on TeamSpeak's
 * own thread: be quick there and never wait for another action, use {@link #then} instead.
 *
 * @param <T> the result, {@link Void} if there is none
 */
public final class Action<T> {

    private final String what;
    private final Logger logger;
    private final CompletableFuture<T> result = new CompletableFuture<>();
    private final List<Action<?>> children = new CopyOnWriteArrayList<>();
    private volatile boolean handled;

    Action(String what, Logger logger) {
        this.what = what;
        this.logger = logger;
    }

    /** An action that has already worked. */
    public static <T> Action<T> completed(T value) {
        return of("finish", CompletableFuture.completedFuture(value));
    }

    /** An action that ends when the future does. {@code what} completes the sentence "Could not ...". */
    public static <T> Action<T> of(String what, CompletableFuture<T> future) {
        Action<T> action = new Action<>(what, null);
        future.whenComplete((v, e) -> {
            if (e == null) {
                action.complete(v);
            } else {
                action.fail(ActionException.from(what, e));
            }
        });
        return action;
    }

    /** Runs when it worked. */
    public Action<T> onDone(Consumer<? super T> handler) {
        result.thenAccept(v -> safely(() -> handler.accept(v)));
        return this;
    }

    /** Runs when it did not work. TeamSpeak then no longer shows the error itself. */
    public Action<T> onError(Consumer<? super ActionException> handler) {
        handled = true;
        result.whenComplete((v, e) -> {
            if (e != null) {
                safely(() -> handler.accept(ActionException.from(what, e)));
            }
        });
        return this;
    }

    /** The same action with its result turned into something else. */
    public <R> Action<R> map(Function<? super T, ? extends R> change) {
        return then(v -> {
            Action<R> done = new Action<>(what, logger);
            done.complete(change.apply(v));
            return done;
        });
    }

    /** Does the next thing once this one worked; the returned action ends with the last one and carries any error. */
    public <R> Action<R> then(Function<? super T, Action<R>> next) {
        Action<R> all = new Action<>(what, logger);
        children.add(all);
        result.whenComplete((v, e) -> {
            if (e != null) {
                all.fail(ActionException.from(what, e));
                return;
            }
            try {
                Action<R> second = next.apply(v);
                second.children.add(all);
                second.result.whenComplete((r, e2) -> {
                    if (e2 == null) {
                        all.complete(r);
                    } else {
                        all.fail(ActionException.from(second.what, e2));
                    }
                });
            } catch (RuntimeException | Error problem) {
                all.fail(ActionException.from(what, problem));
            }
        });
        return all;
    }

    /** For waiting on a thread of your own or for combining several; never wait on TeamSpeak's thread. */
    public CompletableFuture<T> future() {
        handled = true;
        return result.copy();
    }

    /** Whether the answer is there, good or bad. */
    public boolean isFinished() {
        return result.isDone();
    }

    // --- for Requests -----------------------------------------------------------------------

    String what() {
        return what;
    }

    void complete(T value) {
        result.complete(value);
    }

    void fail(ActionException e) {
        if (result.completeExceptionally(e) && children.isEmpty() && logger != null) {
            // A moment later, so that handlers added right after an immediate failure count.
            CompletableFuture.delayedExecutor(1, TimeUnit.SECONDS).execute(() -> {
                if (!isHandled() && children.isEmpty()) {
                    logger.warn("{}", e.getMessage());
                }
            });
        }
    }

    /** Runs in any case, without counting as an error handler. */
    void whenSettled(Runnable r) {
        result.whenComplete((v, e) -> r.run());
    }

    /** Whether somebody looks at errors of this action or of one that builds on it. */
    boolean isHandled() {
        return handled || children.stream().anyMatch(Action::isHandled);
    }

    private void safely(Runnable handler) {
        try {
            handler.run();
        } catch (RuntimeException | Error e) {
            if (logger != null) {
                logger.error("A handler of '{}' failed", what, e);
            } else {
                Thread t = Thread.currentThread();
                t.getUncaughtExceptionHandler().uncaughtException(t, e);
            }
        }
    }
}
