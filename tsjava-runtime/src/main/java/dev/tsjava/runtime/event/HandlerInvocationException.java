package dev.tsjava.runtime.event;

/** Wraps exceptions thrown by reflective {@code @Subscribe} handlers. */
final class HandlerInvocationException extends RuntimeException {

    private static final long serialVersionUID = 1L;

    HandlerInvocationException(Throwable cause) {
        super(cause);
    }
}
