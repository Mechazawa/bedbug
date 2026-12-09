import { world } from "@minecraft/server";

// The controls of a played sound. The chime's definition gives it a second of game time, which the
// server counts; `tp:hum` has no definition and plays four seconds on the client.
//
// `/scriptevent tp:sound_bounds` calls each control with a value outside its bounds and tags the
// player with the error's name, its bounds and the argument's index, then once with values inside
// them. `tp:sound_pause` plays the chime and pauses it at once, `tp:sound_resume` resumes it, and
// `tp:sound_seek` plays it from half way. `tp:sound_position` tags how far into the second the
// last of them is, in ticks, and a completed one tags the player with its label.
// `tp:sound_hum <command>` plays the hum to the player or changes it, for a client to hear.

// Each player has a sound of its own, because the tests asking run side by side.
const held = new Map();
const hums = new Map();
const awaited = new Map();

world.afterEvents.soundCompleted.subscribe(({ soundInstanceId }) => {
    const sound = awaited.get(soundInstanceId);
    if (sound === undefined) return;
    awaited.delete(soundInstanceId);
    sound.player.addTag(`tp:sound_done_${sound.label}`);
});

function chime(player, label) {
    const sound = player.playSound("tp:sprite.chime");
    awaited.set(sound.id, { player, label });
    return sound;
}

export function testTheBounds(player) {
    const sound = player.playSound("tp:sprite.chime");
    const calls = {
        pitch_low: () => sound.setPitch(0),
        pitch_high: () => sound.setPitch(10.5),
        volume_low: () => sound.setVolume(-0.5),
        volume_high: () => sound.setVolume(11),
        seek_low: () => sound.seekTo(-1),
        seek_past: () => sound.seekTo(1.5),
        fade_time: () => sound.fade(-1, 1),
        fade_volume: () => sound.fade(1, -1),
    };
    Object.entries(calls).forEach(([name, call]) => {
        try {
            call();
            player.addTag(`tp:sound_bound_${name}_passed`);
        } catch (error) {
            player.addTag(`tp:sound_bound_${name}_${error.constructor.name}_${error.minValue}_${error.maxValue}`
                + `_${error.index}`);
        }
    });
    sound.setPitch(10);
    sound.setVolume(0);
    sound.fade(0, 0);
    sound.seekTo(1);
    player.addTag("tp:sound_bound_inside");
    sound.stop();
}

export function pauseTheChime(player) {
    held.set(player.id, chime(player, "paused"));
    held.get(player.id).pause();
}

export function resumeTheChime(player) {
    held.get(player.id)?.resume();
}

export function seekTheChime(player) {
    held.set(player.id, chime(player, "sought"));
    held.get(player.id).seekTo(0.5);
}

export function tagThePosition(player) {
    player.addTag(`tp:sound_position_${Math.round(held.get(player.id).durationInfo.getPlaybackPosition() * 20)}`);
}

export function changeTheHum(player, command) {
    const [action, first, second] = command.split(" ");
    if (action === "play") {
        hums.set(player.id, player.playSound("tp:hum", { volume: 1, pitch: 1 }));
        player.addTag(`tp:hum_${hums.get(player.id).id}`);
        return;
    }
    const hum = hums.get(player.id);
    switch (action) {
        case "volume": hum.setVolume(Number(first)); break;
        case "pitch": hum.setPitch(Number(first)); break;
        case "pause": hum.pause(); break;
        case "resume": hum.resume(); break;
        case "seek": hum.seekTo(Number(first)); break;
        case "fade": hum.fade(Number(first), Number(second)); break;
        case "stop": hum.stop(); break;
        default: break;
    }
}
