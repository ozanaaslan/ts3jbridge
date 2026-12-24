// @name        Widgets
// @version     1.0.0
// @author      ts3jbridge
// @description Small panels in the info area. Move and hide them with Plugins > Edit widgets.
// @autostart   false

// A widget is a function that says what to show. After a click it is called again.
let rolled = "Good luck!";
widget("Dice", w => [
    w.title(rolled),
    w.row(
        w.button("Roll", () => { rolled = "You rolled " + (1 + Math.floor(Math.random() * 6)); }),
        w.button("Tell the channel", () => { if (server) server.currentChannel.sendMessage(rolled); })
    )
]);

// Drawn again by itself when somebody joins, leaves or moves.
widget("My channel", (w, server) => {
    if (!server) return "Not connected";
    const people = server.currentChannel.clients;
    return [
        w.bold(server.currentChannel.name),
        w.list(people.map(c => c.nickname), (name, index) => show("That is " + name))
    ];
});

// store keeps values over restarts. "every" draws again every so many seconds.
let end = 0;
widget("Timer", { every: 1 }, w => {
    const minutes = store.get("minutes", 5);
    const left = Math.max(0, Math.ceil((end - Date.now()) / 1000));
    if (left === 0) {
        return [
            w.slider(minutes + " minutes", 1, 60, minutes, v => store.set("minutes", Math.round(v))),
            w.button("Start", () => { end = Date.now() + store.get("minutes", 5) * 60000; })
        ];
    }
    return [
        w.bar(Math.floor(left / 60) + ":" + String(left % 60).padStart(2, "0"), left / (minutes * 60)),
        w.button("Stop", () => { end = 0; })
    ];
});
