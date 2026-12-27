package at.ioexception.mcaddon.bedrock.model;

import at.ioexception.mcaddon.bedrock.molang.MolangParser;
import at.ioexception.mcaddon.util.Json;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import net.minecraft.core.Direction;
import net.minecraft.world.phys.AABB;
import org.joml.Vector2f;
import org.joml.Vector3f;

import java.util.ArrayList;
import java.util.EnumMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Reads one geometry out of a pack's `models/entity` JSON. */
public final class GeometryParser {

    private GeometryParser() {
    }

    public static BedrockGeometry readGeometry(String identifier, JsonObject json) {
        JsonObject description = json.getAsJsonObject("description");
        List<BedrockBone> bones = new ArrayList<>();
        if (json.has("bones")) {
            for (JsonElement bone : json.getAsJsonArray("bones")) bones.add(readBone(bone.getAsJsonObject()));
        }
        return new BedrockGeometry(
            identifier,
            (int) Json.number(description, "texture_width", 64),
            (int) Json.number(description, "texture_height", 64),
            visibleBounds(
                (float) Json.number(description, "visible_bounds_width", 0),
                (float) Json.number(description, "visible_bounds_height", 0),
                optionalVector(description, "visible_bounds_offset")),
            List.copyOf(bones),
            json.has("item_display_transforms") && json.get("item_display_transforms").isJsonObject()
                ? json.getAsJsonObject("item_display_transforms") : null);
    }

    /**
     * The box the model fills, measured in blocks about a point above the entity's feet.
     *
     * A geometry that gives no width or no height has nothing to say about its extent, which is
     * what a null stands for.
     */
    private static AABB visibleBounds(float width, float height, Vector3f offset) {
        if (width <= 0f || height <= 0f) return null;

        float halfWidth = width / 2f;
        float halfHeight = height / 2f;
        return new AABB(
            offset.x - halfWidth, offset.y - halfHeight, offset.z - halfWidth,
            offset.x + halfWidth, offset.y + halfHeight, offset.z + halfWidth);
    }

    private static BedrockBone readBone(JsonObject json) {
        // A cube's own mirror and inflate replace the bone's rather than adding to them.
        boolean mirror = json.has("mirror") && json.get("mirror").getAsBoolean();
        float inflate = (float) Json.number(json, "inflate", 0f);

        List<BedrockCube> cubes = new ArrayList<>();
        if (json.has("cubes")) {
            for (JsonElement cube : json.getAsJsonArray("cubes")) {
                cubes.add(readCube(cube.getAsJsonObject(), mirror, inflate));
            }
        }

        List<BedrockTextureMesh> textureMeshes = new ArrayList<>();
        if (json.has("texture_meshes")) {
            for (JsonElement mesh : json.getAsJsonArray("texture_meshes")) {
                textureMeshes.add(readTextureMesh(mesh.getAsJsonObject()));
            }
        }

        Map<String, BedrockLocator> locators = new LinkedHashMap<>();
        if (json.has("locators")) {
            for (Map.Entry<String, JsonElement> locator : json.getAsJsonObject("locators").entrySet()) {
                BedrockLocator read = readLocator(locator.getValue());
                if (read != null) locators.put(locator.getKey(), read);
            }
        }

        return new BedrockBone(
            json.get("name").getAsString(),
            json.has("parent") ? json.get("parent").getAsString() : null,
            optionalVector(json, "pivot"),
            // The 1.8 shape writes the resting rotation under either name, never a different one
            // under each, so the newer spelling stands in for both wherever it is present.
            optionalVector(json, "rotation", "bind_pose_rotation"),
            json.has("neverRender") && json.get("neverRender").getAsBoolean(),
            json.has("binding") ? MolangParser.parse(json.get("binding").getAsString()) : null,
            List.copyOf(cubes),
            List.copyOf(textureMeshes),
            Map.copyOf(locators));
    }

    /** A locator written as a point, or as an object naming its offset; null where it names none. */
    private static BedrockLocator readLocator(JsonElement value) {
        if (value.isJsonArray()) return new BedrockLocator(vector(value.getAsJsonArray()), new Vector3f(), false);

        JsonObject json = value.getAsJsonObject();
        if (!json.has("offset")) return null;
        return new BedrockLocator(
            vector(json.getAsJsonArray("offset")),
            optionalVector(json, "rotation"),
            json.has("ignore_inherited_scale") && json.get("ignore_inherited_scale").getAsBoolean());
    }

    private static BedrockTextureMesh readTextureMesh(JsonObject json) {
        return new BedrockTextureMesh(
            json.get("texture").getAsString(),
            optionalVector(json, "position"),
            optionalVector(json, "local_pivot"),
            optionalVector(json, "rotation"),
            json.has("scale") ? vector(json.getAsJsonArray("scale")) : new Vector3f(1f),
            !json.has("use_pixel_depth") || json.get("use_pixel_depth").getAsBoolean());
    }

    private static BedrockCube readCube(JsonObject json, boolean boneMirror, float boneInflate) {
        Vector3f size = optionalVector(json, "size");
        return new BedrockCube(
            optionalVector(json, "origin"),
            size,
            (float) Json.number(json, "inflate", boneInflate),
            json.has("mirror") ? json.get("mirror").getAsBoolean() : boneMirror,
            optionalVector(json, "pivot"),
            optionalVector(json, "rotation"),
            readUv(json.get("uv"), size));
    }

    private static CubeUv readUv(JsonElement json, Vector3f cube) {
        if (json == null || json.isJsonNull()) return new CubeUv.Box(0, 0);

        if (json.isJsonArray()) {
            JsonArray array = json.getAsJsonArray();
            return new CubeUv.Box((float) Json.number(array.get(0), 0), (float) Json.number(array.get(1), 0));
        }

        Map<Direction, FaceUv> faces = new EnumMap<>(Direction.class);
        for (Map.Entry<String, JsonElement> face : json.getAsJsonObject().entrySet()) {
            Direction direction = directionOf(face.getKey());
            if (direction == null) continue;

            JsonObject value = face.getValue().getAsJsonObject();
            JsonArray uv = value.getAsJsonArray("uv");
            JsonArray size = value.getAsJsonArray("uv_size");
            // A face that declares no patch size maps the box as seen from that face.
            Vector2f fallback = faceSize(direction, cube);
            faces.put(direction, new FaceUv(
                (float) Json.number(uv.get(0), 0), (float) Json.number(uv.get(1), 0),
                size == null ? fallback.x : (float) Json.number(size.get(0), 0),
                size == null ? fallback.y : (float) Json.number(size.get(1), 0),
                (int) Json.number(value, "uv_rotation", 0),
                value.has("material_instance") ? value.get("material_instance").getAsString() : null));
        }
        return new CubeUv.PerFace(Map.copyOf(faces));
    }

    /** How wide and how tall a box looks from one of its faces. */
    private static Vector2f faceSize(Direction face, Vector3f cube) {
        return switch (face) {
            case NORTH, SOUTH -> new Vector2f(cube.x, cube.y);
            case EAST, WEST -> new Vector2f(cube.z, cube.y);
            case UP, DOWN -> new Vector2f(cube.x, cube.z);
        };
    }

    /**
     * Bedrock names faces by compass direction with the model facing north, which is how Minecraft
     * names them too, so the mapping is one to one.
     */
    private static Direction directionOf(String name) {
        return switch (name) {
            case "north" -> Direction.NORTH;
            case "south" -> Direction.SOUTH;
            case "east" -> Direction.EAST;
            case "west" -> Direction.WEST;
            case "up" -> Direction.UP;
            case "down" -> Direction.DOWN;
            default -> null;
        };
    }

    /** The first of these fields the object carries, or the origin when it carries none of them. */
    private static Vector3f optionalVector(JsonObject json, String... fields) {
        for (String field : fields) {
            if (json.has(field)) return vector(json.getAsJsonArray(field));
        }
        return new Vector3f();
    }

    private static Vector3f vector(JsonArray array) {
        return new Vector3f((float) Json.number(array.get(0), 0), (float) Json.number(array.get(1), 0),
            (float) Json.number(array.get(2), 0));
    }

}
