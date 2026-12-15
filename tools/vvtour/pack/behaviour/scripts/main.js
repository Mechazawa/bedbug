// The Vibrant Visuals tour. A guide book, given on joining and kept in the inventory, opens the
// menu of scenes; `/vvtour:menu` and `/scriptevent vvtour:menu` open it too. Picking a scene moves
// the player to its stage, builds the stage the first time, sets the time, the weather and the
// scene's fog, and names what to look at. While a player is on a scene the book opens that scene's
// card instead, with the next and the previous scene, the menu and a way back to where the tour
// started.
//
// `/scriptevent vvtour:go <scene> [x z]` goes to a scene directly; `x z` puts a rain or snow stage
// there instead of on the spot the tour finds for it. It does not ask for the confirmation.
//
// The tour changes the world: its stages stay in the world, it loads chunks and it changes the time
// and the weather. Before the first scene of a world, the menu and the card ask once for a yes, which
// the world keeps. A "Not now" is asked again the next time.

import {
    CommandPermissionLevel, CustomCommandStatus, ItemLockMode, ItemStack, WeatherType, system, world,
} from "@minecraft/server";
import { ActionFormData, FormCancelationReason, MessageFormData } from "@minecraft/server-ui";
import { SCENES, STAGE_VERSIONS } from "./scenes.js";

const GUIDE = "vvtour:guide";
const FOG_LAYER = "vvtour";
const FLOOR_Y = 150;
const SCENE = "vvtour:scene";
const RETURN = "vvtour:return";
const RULES = "vvtour:rules";
const WELCOMED = "vvtour:welcomed";
const AGREED = "vvtour:agreed";
const ICON = name => `textures/vvtour/ui/${name}`;

// The spots a rain or a snow stage may stand on: rings round the row of stages, none of them within
// 600 blocks of another stage.
const CANDIDATES = [1500, 3000, 6000, 10000].flatMap(radius => [0, 1, 2, 3, 4, 5, 6, 7].map(step => ({
    x: Math.round(14000 + radius * Math.cos(step * Math.PI / 4 + radius)),
    z: Math.round(12000 + radius * Math.sin(step * Math.PI / 4 + radius)),
}))).filter(spot => SCENES.every(scene => scene.origin === null
    || Math.hypot(spot.x - scene.origin[0], spot.z - scene.origin[2]) > 600));

// Which biomes a weather scene may stand in, by the words in their identifiers in either edition.
const COLD = /frozen|ice|snow|cold_taiga|cold_beach|jagged|grove/;
const DRY = /desert|savanna|mesa|badlands|nether|the_end|end_|basalt|crimson|warped|soul_sand/;
const SUITS = {
    rain: id => !COLD.test(id) && !DRY.test(id),
    snow: id => COLD.test(id),
};

const overworld = () => world.getDimension("overworld");
const wait = ticks => new Promise(resolve => system.runTimeout(resolve, ticks));
const touring = player => player.getDynamicProperty(SCENE) !== undefined;

// A command that finds nothing to do, such as removing a fog layer nobody pushed, may throw.
function quietly(run) {
    try {
        run();
    } catch {
        // Nothing was there to change.
    }
}

// A later trip of the same player makes an earlier one stop where it stands.
const trips = new Map();

function sceneIndex(player) {
    const index = player.getDynamicProperty(SCENE);
    return typeof index === "number" && SCENES[index] !== undefined ? index : undefined;
}

function show(form, player, tries = 0) {
    return form.show(player).then(response => {
        if (response.canceled && response.cancelationReason === FormCancelationReason.UserBusy && tries < 60) {
            return wait(5).then(() => show(form, player, tries + 1));
        }
        return response;
    });
}

function begin(player, index) {
    if (touring(player) || world.getDynamicProperty(AGREED) === true) {
        go(player, index);
        return;
    }
    const form = new MessageFormData()
        .title("This tour changes your world")
        .body("This tour changes the world it runs in.\n\n"
            + "- It builds stages far from spawn, near x 12000 and z 12000. The stages stay in the world.\n"
            + "- It loads chunks there.\n"
            + "- It changes the time and the weather. It stops the day and weather cycles while you tour.\n\n"
            + "Use it only in a new world that you do not mind changing. Do not use it in a world that you"
            + " want to keep as it is.")
        .button1("Build the tour here")
        .button2("Not now");
    show(form, player).then(response => {
        if (response.canceled || response.selection !== 0) return;
        world.setDynamicProperty(AGREED, true);
        go(player, index);
    });
}

function openGuide(player) {
    const index = sceneIndex(player);
    if (index === undefined) {
        openMenu(player);
    } else {
        openCard(player, index);
    }
}

function openMenu(player) {
    const form = new ActionFormData()
        .title("Vibrant Visuals Tour")
        .body("This tour changes the world it runs in. Use it only in a new world.\n\nPick a scene. Each one stands on a stage of its own and shows one part of Vibrant Visuals."
            + " Use the guide book again on a scene for the next one.\n\nIn Java, play with Bedbug and Iris,"
            + " set Graphics Mode to Vibrant Visuals and accept the Bedrock visuals download.");
    SCENES.forEach(scene => form.button(`${scene.name}\n${scene.description}`, scene.icon));
    const leaving = touring(player);
    if (leaving) form.button("Leave the tour\nBack to where you started", ICON("leave"));
    show(form, player).then(response => {
        if (response.canceled || response.selection === undefined) return;
        if (response.selection < SCENES.length) {
            begin(player, response.selection);
        } else if (leaving) {
            leave(player);
        }
    });
}

function openCard(player, index) {
    const scene = SCENES[index];
    const next = SCENES[(index + 1) % SCENES.length];
    const previous = SCENES[(index + SCENES.length - 1) % SCENES.length];
    const choices = [
        [`Next: ${next.name}\n${next.description}`, ICON("next"), () => go(player, (index + 1) % SCENES.length)],
        [`Previous: ${previous.name}\n${previous.description}`, ICON("previous"),
            () => go(player, (index + SCENES.length - 1) % SCENES.length)],
        ["Show this scene again\nThe time, the weather and the view", scene.icon, () => go(player, index)],
        ["All scenes\nThe tour menu", ICON("menu"), () => openMenu(player)],
        ["Leave the tour\nBack to where you started", ICON("leave"), () => leave(player)],
    ];
    const form = new ActionFormData().title(scene.name).body(`${scene.description}\n\n${scene.look}`);
    choices.forEach(([text, icon]) => form.button(text, icon));
    show(form, player).then(response => {
        if (!response.canceled && response.selection !== undefined) choices[response.selection][2]();
    });
}

function holdTheClock() {
    if (world.getDynamicProperty(RULES) === undefined) {
        world.setDynamicProperty(RULES, JSON.stringify({
            day: world.gameRules.doDayLightCycle, weather: world.gameRules.doWeatherCycle,
        }));
    }
    world.gameRules.doDayLightCycle = false;
    world.gameRules.doWeatherCycle = false;
}

function releaseTheClock() {
    const saved = world.getDynamicProperty(RULES);
    if (saved === undefined || world.getAllPlayers().some(touring)) return;
    const rules = JSON.parse(saved);
    world.gameRules.doDayLightCycle = rules.day;
    world.gameRules.doWeatherCycle = rules.weather;
    world.setDynamicProperty(RULES, undefined);
}

async function biomeAt(spot) {
    const dimension = overworld();
    const point = { x: spot.x, y: FLOOR_Y, z: spot.z };
    quietly(() => dimension.runCommand("tickingarea remove vvtour_probe"));
    dimension.runCommand(`tickingarea add circle ${spot.x} ${FLOOR_Y} ${spot.z} 1 vvtour_probe`);
    for (let waited = 0; waited < 600 && !dimension.isChunkLoaded(point); waited += 10) await wait(10);
    const id = dimension.isChunkLoaded(point) ? dimension.getBiome(point)?.id : undefined;
    quietly(() => dimension.runCommand("tickingarea remove vvtour_probe"));
    return id;
}

// The spot a weather scene stands on, found once per world and kept.
async function weatherSpot(player, kind, trip) {
    const key = `vvtour:spot:${kind}`;
    const saved = world.getDynamicProperty(key);
    if (saved !== undefined) return saved === "none" ? undefined : JSON.parse(saved);
    const wanted = kind === "snow" ? "a cold place for snow" : "a place where it rains";
    for (const [index, spot] of CANDIDATES.entries()) {
        if (trips.get(player.id) !== trip) return undefined;
        player.onScreenDisplay.setActionBar(`Looking for ${wanted}: ${index + 1} of ${CANDIDATES.length}`);
        const id = await biomeAt(spot);
        if (id !== undefined && SUITS[kind](id)) {
            world.setDynamicProperty(key, JSON.stringify(spot));
            return spot;
        }
    }
    world.setDynamicProperty(key, "none");
    return undefined;
}

async function standOn(player, scene, origin, trip) {
    const dimension = overworld();
    const [x, y, z, yaw, pitch] = scene.view;
    const view = { x: origin.x + x, y: origin.y + y, z: origin.z + z };
    const [[west, north], [east, south]] = scene.corners;
    const corners = [[west, north], [west, south], [east, north], [east, south]]
        .map(([cornerX, cornerZ]) => ({ x: origin.x + cornerX, y: origin.y, z: origin.z + cornerZ }));
    player.addEffect("slow_falling", 600, { showParticles: false });
    player.teleport(view, { dimension, rotation: { x: pitch, y: yaw } });
    player.onScreenDisplay.setActionBar(`Going to ${scene.name}...`);
    for (let waited = 0; waited < 600 && !corners.every(corner => dimension.isChunkLoaded(corner)); waited += 5) {
        await wait(5);
    }
    if (trips.get(player.id) !== trip) return false;
    const built = `vvtour:built:${scene.stage}:${origin.x},${origin.z}`;
    if (world.getDynamicProperty(built) !== STAGE_VERSIONS[scene.stage]) {
        player.onScreenDisplay.setActionBar(`Building ${scene.name}...`);
        dimension.runCommand(`execute positioned ${origin.x} ${origin.y} ${origin.z} run function vvtour/stage/${scene.stage}`);
        world.setDynamicProperty(built, STAGE_VERSIONS[scene.stage]);
        await wait(10);
    }
    player.teleport(view, { dimension, rotation: { x: pitch, y: yaw } });
    player.removeEffect("slow_falling");
    return true;
}

async function go(player, index, givenSpot) {
    const trip = {};
    trips.set(player.id, trip);
    const scene = SCENES[index];
    if (!touring(player)) {
        const at = player.location;
        player.setDynamicProperty(RETURN, JSON.stringify({
            x: at.x, y: at.y, z: at.z, dimension: player.dimension.id,
            yaw: player.getRotation().y, pitch: player.getRotation().x,
        }));
    }
    player.setDynamicProperty(SCENE, index);
    holdTheClock();

    let origin = scene.origin === null ? undefined : { x: scene.origin[0], y: scene.origin[1], z: scene.origin[2] };
    if (scene.survey !== null) {
        const spot = givenSpot ?? await weatherSpot(player, scene.survey, trip);
        if (spot === undefined) {
            if (trips.get(player.id) === trip) {
                player.sendMessage(`§eNo ${scene.survey === "snow" ? "cold biome" : "rainy biome"} was found near`
                    + " the tour. Snow falls only in a cold biome.");
            }
            return;
        }
        origin = { x: spot.x, y: FLOOR_Y, z: spot.z };
    }
    if (!await standOn(player, scene, origin, trip)) return;

    world.setTimeOfDay(scene.time);
    overworld().setWeather(scene.weather === "rain" ? WeatherType.Rain : WeatherType.Clear, 24000 * 7);
    quietly(() => player.runCommand(`fog @s remove ${FOG_LAYER}`));
    player.runCommand(`fog @s push ${scene.fog} ${FOG_LAYER}`);
    if (scene.underwater) {
        player.addEffect("water_breathing", 20 * 60 * 20, { showParticles: false });
    }
    player.onScreenDisplay.setTitle(scene.name, {
        subtitle: scene.description, fadeInDuration: 10, stayDuration: 70, fadeOutDuration: 20,
    });
    player.sendMessage(`§6${scene.name}§r: ${scene.look} §7Use the guide book for the next scene.`);
    for (let shown = 0; shown < 6 && trips.get(player.id) === trip; shown++) {
        await wait(shown === 0 ? 100 : 50);
        if (trips.get(player.id) === trip) player.onScreenDisplay.setActionBar(scene.look);
    }
}

function leave(player) {
    trips.set(player.id, {});
    const saved = player.getDynamicProperty(RETURN);
    player.setDynamicProperty(SCENE, undefined);
    player.setDynamicProperty(RETURN, undefined);
    quietly(() => player.runCommand(`fog @s remove ${FOG_LAYER}`));
    player.removeEffect("water_breathing");
    player.removeEffect("slow_falling");
    if (saved !== undefined) {
        const back = JSON.parse(saved);
        player.teleport({ x: back.x, y: back.y, z: back.z },
            { dimension: world.getDimension(back.dimension), rotation: { x: back.pitch, y: back.yaw } });
    }
    releaseTheClock();
    player.sendMessage("§6Vibrant Visuals Tour§r: you are back where you started.");
}

function holdsGuide(player) {
    const container = player.getComponent("minecraft:inventory")?.container;
    if (container === undefined) return true;
    for (let slot = 0; slot < container.size; slot++) {
        if (container.getItem(slot)?.typeId === GUIDE) return true;
    }
    return false;
}

function guideNearby(player) {
    return player.dimension.getEntities({ type: "minecraft:item", location: player.location, maxDistance: 8 })
        .some(item => item.getComponent("minecraft:item")?.itemStack?.typeId === GUIDE);
}

// A player with no room in the inventory gets the book at their feet, once while it lies there. A book
// lying on the ground cannot be locked to the inventory.
function giveGuide(player) {
    if (holdsGuide(player) || guideNearby(player)) return;
    const guide = new ItemStack(GUIDE, 1);
    guide.lockMode = ItemLockMode.inventory;
    guide.keepOnDeath = true;
    if (player.getComponent("minecraft:inventory")?.container?.addItem(guide) === undefined) return;
    const dropped = new ItemStack(GUIDE, 1);
    dropped.keepOnDeath = true;
    player.dimension.spawnItem(dropped, player.location);
}

system.beforeEvents.startup.subscribe(event => {
    event.customCommandRegistry.registerCommand({
        name: "vvtour:menu",
        description: "Opens the Vibrant Visuals Tour menu.",
        permissionLevel: CommandPermissionLevel.Any,
        cheatsRequired: false,
    }, origin => {
        const player = origin.sourceEntity;
        if (player?.typeId !== "minecraft:player") {
            return { status: CustomCommandStatus.Failure, message: "Only a player can open the tour menu." };
        }
        system.run(() => openMenu(player));
        return { status: CustomCommandStatus.Success };
    });
});

world.afterEvents.itemUse.subscribe(event => {
    if (event.itemStack?.typeId === GUIDE) openGuide(event.source);
});

world.afterEvents.playerSpawn.subscribe(event => {
    const player = event.player;
    giveGuide(player);
    if (event.initialSpawn && player.getDynamicProperty(WELCOMED) === undefined) {
        player.setDynamicProperty(WELCOMED, true);
        player.onScreenDisplay.setTitle("Vibrant Visuals Tour", {
            subtitle: "Use the guide book to start", fadeInDuration: 10, stayDuration: 80, fadeOutDuration: 20,
        });
        player.sendMessage("§6Vibrant Visuals Tour§r: use the tour guide book in your inventory, or type"
            + " /vvtour:menu, to pick a scene.");
    }
});

system.runInterval(() => world.getAllPlayers().forEach(giveGuide), 100);

system.afterEvents.scriptEventReceive.subscribe(event => {
    const player = event.sourceEntity;
    if (player?.typeId !== "minecraft:player") return;
    if (event.id === "vvtour:menu") openMenu(player);
    if (event.id !== "vvtour:go") return;
    const [id, x, z] = event.message.trim().split(/\s+/);
    const index = SCENES.findIndex(scene => scene.id === id);
    if (index < 0) {
        player.sendMessage(`§cNo tour scene ${id}. The scenes are: ${SCENES.map(scene => scene.id).join(", ")}`);
        return;
    }
    const spot = x === undefined ? undefined : { x: Math.floor(Number(x)), z: Math.floor(Number(z)) };
    go(player, index, spot);
});
