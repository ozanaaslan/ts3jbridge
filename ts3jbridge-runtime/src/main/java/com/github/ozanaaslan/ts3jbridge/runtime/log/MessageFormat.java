package com.github.ozanaaslan.ts3jbridge.runtime.log;

/** Replaces {@code {}} placeholders in order, slf4j style. */
public final class MessageFormat {

    private MessageFormat() {}

    public static String format(String message, Object... args) {
        if (message == null) {
            return "null";
        }
        if (args == null || args.length == 0 || !message.contains("{}")) {
            return message;
        }
        StringBuilder sb = new StringBuilder(message.length() + 32);
        int argIndex = 0;
        int i = 0;
        while (i < message.length()) {
            if (argIndex < args.length && message.startsWith("{}", i)) {
                sb.append(String.valueOf(args[argIndex++]));
                i += 2;
            } else {
                sb.append(message.charAt(i++));
            }
        }
        return sb.toString();
    }
}
