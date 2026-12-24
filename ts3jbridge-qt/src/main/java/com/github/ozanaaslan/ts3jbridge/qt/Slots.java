package com.github.ozanaaslan.ts3jbridge.qt;

import io.qt.core.QMetaObject;
import java.util.function.Consumer;

/**
 * Slot objects for QtJambi signal connections.
 *
 * <p>Never connect signals to Java lambdas here: QtJambi takes lambdas apart and looks up the
 * capturing class with {@code Class.forName} from its own class loader, which cannot see
 * ts3jbridge's or a module's classes, so the connection silently never fires. A named class is
 * used as a plain slot object instead.
 */
final class Slots {

    private Slots() {}

    static QMetaObject.Slot0 run(Runnable action) {
        return new Run(action);
    }

    static <A> QMetaObject.Slot1<A> accept(Consumer<A> action) {
        return new Accept<>(action);
    }

    private static final class Run implements QMetaObject.Slot0 {
        private static final long serialVersionUID = 1L;
        private final transient Runnable action;

        Run(Runnable action) {
            this.action = action;
        }

        @Override
        public void invoke() {
            action.run();
        }
    }

    private static final class Accept<A> implements QMetaObject.Slot1<A> {
        private static final long serialVersionUID = 1L;
        private final transient Consumer<A> action;

        Accept(Consumer<A> action) {
            this.action = action;
        }

        @Override
        public void invoke(A value) {
            action.accept(value);
        }
    }
}
