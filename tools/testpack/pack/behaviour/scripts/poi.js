import { PoiBlockOccupancyFilter } from "@minecraft/server";

function at(message) {
    const [x, y, z] = message.split(" ").map(Number);
    return { x, y, z };
}

function names(found) {
    return found.map(one => one.type.name.replace("minecraft:", "")).sort().join("+") || "none";
}

/**
 * Asks the points of interest round the bell at the message's position: a lectern two blocks south
 * of it and a composter five blocks east, and takes the lectern's one ticket.
 */
export function readThePlaces(player, message) {
    const bell = at(message);
    const lectern = { x: bell.x, y: bell.y, z: bell.z + 2 };
    const places = player.dimension.poiManager.blocks;
    const tag = text => player.addTag("tp:poi_" + text);

    const meeting = places.at(bell);
    tag(`at_${meeting?.name}_${meeting?.tickets}_${meeting?.usableRange}`);
    tag(`tags_${meeting?.hasTag("minecraft:village")}_${meeting?.hasTag("acquirable_job_site")}`);
    tag(`same_${meeting?.equals(places.at(bell))}_${meeting?.equals(places.at(lectern))}`);
    tag(`nothing_${places.at({ x: bell.x + 1, y: bell.y, z: bell.z }) === undefined}`);
    tag(`exists_${places.exists(bell, { name: "minecraft:meeting" })}_${places.exists(bell, { name: "minecraft:home" })}`);

    tag("range2_" + names(places.getInRange(() => true, bell, 2)));
    tag("range4_" + names(places.getInRange(() => true, bell, 4)));
    tag("jobs_" + names(places.getInRange({ tags: ["minecraft:acquirable_job_site"] }, bell, 10)));
    tag("square1_" + names(places.getInSquare(type => type.name !== "minecraft:meeting",
        { x: bell.x + 4, y: bell.y + 1, z: bell.z + 1 }, 1)));
    tag("sorted_" + places.getInRangeSorted(() => true, bell, 10)
        .map(pair => pair.poi.type.name.replace("minecraft:", "") + pair.distance).join("+"));

    const taken = places.take({ name: "minecraft:librarian" }, bell, 5);
    tag(`took_${taken?.x - bell.x}_${taken?.y - bell.y}_${taken?.z - bell.z}`);
    tag(`again_${places.take({ name: "minecraft:librarian" }, bell, 5) === undefined}`);
    tag("full_" + names(places.getInRange(() => true, bell, 10, PoiBlockOccupancyFilter.Full)));
    tag("vacant_" + names(places.getInRange(() => true, bell, 10, PoiBlockOccupancyFilter.HasVacancy)));
    tag("tickets_" + places.getInRange({ name: "minecraft:librarian" }, bell, 10)[0]?.tickets);
}

/** Frees the lectern's ticket twice and a block with no place of interest once. */
export function freeThePlaces(player, message) {
    const lectern = at(message);
    const places = player.dimension.poiManager.blocks;
    const freed = [places.release(lectern), places.release(lectern),
        places.release({ x: lectern.x, y: lectern.y + 1, z: lectern.z })];
    player.addTag("tp:poi_released_" + freed.join("_"));
}

/** Adds a lodestone beside the bell, where there is none, and makes the lectern a meeting place. */
export function addPlaces(player, message) {
    const bell = at(message);
    const beside = { x: bell.x + 1, y: bell.y, z: bell.z };
    const lectern = { x: bell.x, y: bell.y, z: bell.z + 2 };
    const places = player.dimension.poiManager.blocks;
    places.addTemporary(beside, "lodestone");
    places.addTemporary(lectern, places.at(bell));
    player.addTag(`tp:poi_added_${places.at(beside)?.name}_${places.at(lectern)?.name}`);
}
