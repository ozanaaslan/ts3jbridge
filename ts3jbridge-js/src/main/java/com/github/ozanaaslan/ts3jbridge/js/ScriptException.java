package com.github.ozanaaslan.ts3jbridge.js;

/** An error in a script, with a message its author can act on (file and line). */
public final class ScriptException extends Exception {

    private static final long serialVersionUID = 1L;

    ScriptException(String message) {
        super(message, null, false, false);
    }
}
