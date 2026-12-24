// @name        JavaScript Example
// @version     1.0.0
// @author      ts3jbridge
// @description A whole module in one file. Edit it, then press Reload in the module manager.
// @autostart   false

// Chat commands: type !dice or !dice 20 in any chat.
// What you return is shown only to you.
command("dice", (msg, sides = 6) => `You rolled ${1 + Math.floor(Math.random() * sides)} (1-${sides})`);

command("who", () => server.currentChannel.clients.map(c => c.nickname).join(", "));

// Values survive a restart.
command("count", () => `You used this command ${store.set("count", store.get("count", 0) + 1)} times`);

// Events
on("connect", e => show(`Welcome to ${e.server.name}!`));
on("join", e => log(e.client.nickname, "is now online"));
on("poke", e => show(`${e.fromName} poked you: ${e.message}`));

// Places in the client
clientMenu("JavaScript: say who this is", c => show(`${c.nickname} is in ${c.channel.name}`));
clientInfo(c => c.isTalking ? "JavaScript says: talking right now" : null);

// The client's own signals, beyond the plugin SDK
onSignal("ServerViewManager", "serverStatusChanged", (id, status) => log(`Server ${id} changed to status ${status}`));

log("Ready");
