// @name        Actions
// @version     1.0.0
// @description Asks the server for things and shows its answers
// @autostart   false

// !groups          all server groups
command("groups", () => {
    server.groups().then(all => show("Groups: " + all.filter(g => g.isRegular).map(g => g.name).join(", ")))
        .catch(e => show(e.message));
});

// !room My room    creates a temporary channel and takes you there
command("room", msg => {
    const name = msg.text.split(" ").slice(1).join(" ") || "Room of " + me.nickname;
    return server.newChannel(name).topic("Made by a module").save()
        .then(channel => show(`Created "${channel.name}"`));
});

// !kick anna       out of the channel; tells you why if the server refuses
command("kick", (msg, name = "") => {
    const found = server.findClients(name);
    if (!name || found.length !== 1) return `${name ? found.length : "No"} matches, please be more precise`;
    return found[0].kickFromChannel("Bye").then(() => show("Done"));
});

// !files           files in your channel
command("files", () => {
    server.currentChannel.files("/").then(files => show(files.length ? files.map(f => f.name).join(", ") : "No files here"))
        .catch(e => show(e.message));
});

// A note shared with everybody in your channel who has this module
let note = "";
const board = widget("Shared note", w => [
    w.text(note || "Nothing here yet"),
    w.input("Write something", text => {
        note = "You: " + text;
        peers.send({ note: text }).catch(e => show(e.message));
    })
]);
peers.on((from, data) => {
    note = from.nickname + ": " + String(data.note).slice(0, 300);
    board.update();
});
