// @name        Greeter
// @version     1.0.0
// @description Greets people who join. Its options are in the module manager under "Settings"
// @autostart   false

const options = settings({
    on: { label: "Greet people who join", value: true },
    text: { label: "Greeting", value: "Hello", help: "The name is added at the end" },
    where: { label: "Where", value: "Only for me", options: ["Only for me", "Private message"] },
    pause: { label: "Seconds to wait first", value: 2, min: 0, max: 60 }
});

on("join", e => {
    if (!options.on) return;
    after(options.pause, () => {
        if (!e.client.exists) return;   // already gone again
        const text = `${options.text} ${e.client.nickname}`;
        if (options.where === "Private message") e.client.sendMessage(text);
        else show(text);
        store.set("greeted", store.get("greeted", 0) + 1);
    });
});

command("greeted", () => `${store.get("greeted", 0)} people so far`);
