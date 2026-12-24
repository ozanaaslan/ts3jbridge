package com.github.ozanaaslan.ts3jbridge.api.settings;

/**
 * Options the user can change in the module manager, on the module's "Settings" page. Create them in
 * {@code onEnable}; they appear in that order.
 *
 * <pre>{@code
 * Setting<String> greeting = settings().text("greeting", "Greeting", "Hello!");
 * show(greeting.get());
 * }</pre>
 *
 * <p>{@code id} is the name in {@code settings.json} and must stay the same between versions.
 */
public interface Settings {

    /** A checkbox. */
    Setting<Boolean> check(String id, String label, boolean fallback);

    /** A line of text. Saved as plain text, so not meant for passwords. */
    Setting<String> text(String id, String label, String fallback);

    /** A whole number from {@code min} to {@code max}. */
    Setting<Integer> number(String id, String label, int fallback, int min, int max);

    /** One of several texts. */
    Setting<String> choice(String id, String label, String fallback, String... options);
}
