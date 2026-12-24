package com.github.ozanaaslan.ts3jbridge.runtime.log;

import com.github.ozanaaslan.ts3jbridge.api.log.Logger;

final class SimpleLogger implements Logger {

    private final RuntimeLog log;
    private final String name;

    SimpleLogger(RuntimeLog log, String name) {
        this.log = log;
        this.name = name;
    }

    @Override
    public void log(Level level, String message, Object... args) {
        if (level == Level.DEBUG && !isDetailed()) {
            return;
        }
        Throwable error = args.length > 0 && args[args.length - 1] instanceof Throwable t ? t : null;
        log.write(name, level, MessageFormat.format(message, args), error);
    }

    @Override
    public boolean isDetailed() {
        return log.isDetailed(name);
    }

    @Override
    public String name() {
        return name;
    }
}
