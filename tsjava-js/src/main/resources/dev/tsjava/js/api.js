// The functions a .js module can use. Evaluates to a function that adds them to the script's global scope.
(function (host, global) {
    function text(values) {
        return Array.prototype.map.call(values, function (v) {
            return v !== null && typeof v === "object" && !(v instanceof Error) && (Array.isArray(v) || Object.getPrototypeOf(v) === Object.prototype)
                ? JSON.stringify(v) : String(v);
        }).join(" ");
    }
    function fn(f, where) {
        if (typeof f !== "function") throw new TypeError(where + " needs a function as its last parameter");
        return f;
    }
    // What on(), every() etc. return: call stop() to end it early.
    function handle(subscription) {
        return { stop: function () { subscription.unsubscribe(); } };
    }
    function value(name, get) {
        Object.defineProperty(global, name, { get: get, enumerable: true });
    }

    // --- output
    global.show = function () { host.show(text(arguments)); };
    global.log = function () { host.log(text(arguments)); };
    global.console = { log: global.log };

    // --- TeamSpeak
    value("server", function () { return host.currentServer(); });
    value("servers", function () { return host.servers(); });
    value("me", function () { var s = host.currentServer(); return s === null ? null : s.self; });
    value("sdk", function () { return host.teamSpeak().sdk(); });
    value("ui", function () { return host.ui(); });
    value("module", function () { return host.module(); });

    // --- reacting
    global.on = function (event, f) { return handle(host.on(event, fn(f, "on(event, ...)"))); };
    global.command = function (name, options, f) {
        if (typeof options === "function") { f = options; options = {}; }
        return handle(host.command(name, !!options.everyone, fn(f, "command(name, ...)")));
    };
    global.every = function (seconds, f) { return handle(host.every(seconds, fn(f, "every(seconds, ...)"))); };
    global.after = function (seconds, f) { return handle(host.after(seconds, fn(f, "after(seconds, ...)"))); };
    global.onStop = function (f) { host.onStop(fn(f, "onStop(...)")); };

    // --- places in the client
    global.menu = function (label, f) { host.menu(label, fn(f, "menu(text, ...)")); };
    global.button = function (label, tip, f) {
        if (typeof tip === "function") { f = tip; tip = label; }
        host.button(label, tip, fn(f, "button(text, ...)"));
    };
    global.clientMenu = function (label, f) { return handle(host.clientMenu(label, fn(f, "clientMenu(text, ...)"))); };
    global.channelMenu = function (label, f) { return handle(host.channelMenu(label, fn(f, "channelMenu(text, ...)"))); };
    global.hotkey = function (id, description, f) { return handle(host.hotkey(id, description, fn(f, "hotkey(id, description, ...)"))); };
    global.clientInfo = function (f) { return handle(host.clientInfo(fn(f, "clientInfo(...)"))); };
    global.channelInfo = function (f) { return handle(host.channelInfo(fn(f, "channelInfo(...)"))); };
    global.serverInfo = function (f) { return handle(host.serverInfo(fn(f, "serverInfo(...)"))); };

    // --- the client's own Qt objects
    global.onSignal = function (className, signal, f) { return handle(host.onSignal(className, signal, fn(f, "onSignal(class, signal, ...)"))); };
    global.onObject = function (className, f) { return handle(host.onObject(className, fn(f, "onObject(class, ...)"))); };

    global.intercept = function (className, eventType, f) { return handle(host.intercept(className, eventType, fn(f, "intercept(class, event, ...)"))); };
    global.change = function (className, property, v) { return handle(host.change(className, property, v)); };

    // --- sound; effects: volume, robot, echo, muffled, telephone, distortion, pitch
    function amount(v) { return v === undefined ? null : v; }
    function sound(s) {
        return { stop: function () { s.stop(); }, pause: function () { s.setPaused(true); }, resume: function () { s.setPaused(false); } };
    }
    global.audio = {
        mic: function (effect, a) { return handle(host.microphone(effect, amount(a))); },
        voice: function (client, effect, a) { return handle(host.voice(client, effect, amount(a))); },
        voices: function (effect, a) { return handle(host.voices(effect, amount(a))); },
        output: function (effect, a) { return handle(host.output(effect, amount(a))); },
        play: function (file, options) {
            var s = host.play(file, !!(options && options.loop));
            var o = sound(s);
            o.at = function (x, y, z) { s.at(x, y, z); return o; };
            return o;
        },
        speak: function (file) { return sound(host.speak(file)); },
        speakTone: function (hertz, seconds) { return sound(host.speakTone(hertz, seconds)); }
    };
    global.space = {
        place: function (client, x, y, z) { host.place(client, x, y, z); },
        circle: function (clients, radius) { host.circle(clients, radius); },
        listenAt: function (x, y, z) { host.listenAt(x, y, z); },
        look: function (x, z) { host.look(x, z); },
        range: function (distance) { host.range(distance); },
        reset: function () { host.resetSpace(); }
    };

    // --- values that survive a restart (config/<module>/store.json)
    var data = null;
    function store() { return data === null ? (data = JSON.parse(host.readStore())) : data; }
    global.store = {
        get: function (key, fallback) { var s = store(); return Object.prototype.hasOwnProperty.call(s, key) ? s[key] : fallback; },
        set: function (key, v) { store()[key] = v; host.writeStore(JSON.stringify(data, null, 2)); return v; }
    };
})
