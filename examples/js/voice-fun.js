// @name        Voice Fun
// @version     1.0.0
// @author      ts3jbridge
// @description Voice effects and 3D sound. Nothing happens until you use one of the commands.
// @autostart   false

// !voice robot   changes your voice for everybody else         !voice off   back to normal
// !others muffled   changes how you hear everybody else        !others off
// Effects: volume, robot, echo, muffled, telephone, distortion, pitch. A number sets the strength: !voice pitch -4
let mine = null;
let others = null;

command("voice", (msg, effect = "robot", amount) => {
    if (mine) mine.stop();
    mine = effect === "off" ? null : audio.mic(effect, amount === undefined ? undefined : Number(amount));
    return mine ? `Others now hear you with "${effect}"` : "Your voice is normal again";
});

command("others", (msg, effect = "telephone", amount) => {
    if (others) others.stop();
    others = effect === "off" ? null : audio.voices(effect, amount === undefined ? undefined : Number(amount));
    return others ? `You now hear everybody with "${effect}"` : "Everybody sounds normal again";
});

// !surround   everybody in your channel talks from another direction (use headphones)   !surround off
command("surround", (msg, mode) => {
    space.reset();
    if (mode === "off") return "Everybody is back in the middle";
    const people = server.currentChannel.clients.filter(c => !c.isSelf);
    space.circle(people, 2);
    return `${people.length} people are standing around you: ${people.map(c => c.nickname).join(", ")}`;
});

// !beep   everybody in your channel hears a short tone
command("beep", () => { audio.speakTone(660, 0.4); });
