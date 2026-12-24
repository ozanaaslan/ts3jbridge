// @name        Client Tweaks
// @version     1.0.0
// @author      ts3jbridge
// @description Changes the client itself. Nothing happens until you use one of the commands.
// @autostart   false

// !color hotpink   colours the status bar          !color off   puts it back
let color = null;
command("color", (msg, name = "hotpink") => {
    if (color) color.stop();
    color = name === "off" ? null : change("QStatusBar", "styleSheet", `background: ${name}`);
    return color ? `Status bar is ${name}` : "Status bar is back to normal";
});

// !guard   the main window can no longer be closed   !guard again   turns that off
let guard = null;
command("guard", () => {
    if (guard) {
        guard.stop();
        guard = null;
        return "You can close TeamSpeak again";
    }
    guard = intercept("MainWindow", "Close", e => {
        e.cancel();
        show("Closing was blocked. Type !guard to allow it.");
    });
    return "Closing the window is blocked now";
});

// !lists   shows which lists, tables and trees the open windows have, and how many rows are in them
command("lists", () => {
    ui.objects().ofClass("QAbstractItemView").then(views => views.forEach(view =>
        view.items().then(rows => show(`${view.className} "${view.objectName}": ${rows.length} rows`))));
    return "Looking...";
});
