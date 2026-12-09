package at.ioexception.mcaddon.bedrock.shape;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.mojang.serialization.JsonOps;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.ComponentSerialization;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;

import java.util.List;

/**
 * A script's `TextPrimitive` as one player's client is told to draw it.
 *
 * The text is already built for that player. A shape attached to an entity carries the entity's
 * network id and its location as the offset from the entity's feet; any other carries -1 and its
 * place in the world. A render distance of -1 is the client's own. The gap between lines is in font
 * pixels, so it grows with the scale as the text does.
 */
public record ShownText(int id, Vec3 location, int entity, int colour, float pitch, float yaw, float roll,
    float scale, double renderDistance, Component text, float lineGap, int background, boolean depthTest,
    boolean backfaceVisible, boolean textBackfaceVisible, boolean useRotation) {
    /** The kind every player's whole set of shapes is sent under. */
    public static final String KIND = "primitive_shapes";

    /** Where the shape stands in this level, or null while the entity it is attached to is not there. */
    public Vec3 placeIn(Level level, float partialTick) {
        if (entity < 0) return location;

        Entity attached = level.getEntity(entity);
        return attached == null ? null : attached.getPosition(partialTick).add(location);
    }

    public static String encode(List<ShownText> shown) {
        JsonArray all = new JsonArray();
        shown.forEach(each -> all.add(each.encode()));
        return all.toString();
    }

    public static List<ShownText> decode(String body) {
        return JsonParser.parseString(body).getAsJsonArray().asList().stream()
            .map(each -> decode(each.getAsJsonObject())).toList();
    }

    private JsonObject encode() {
        JsonObject shape = new JsonObject();
        shape.addProperty("id", id);
        shape.add("at", triple(location.x, location.y, location.z));
        shape.addProperty("entity", entity);
        shape.addProperty("colour", colour);
        shape.add("rotation", triple(pitch, yaw, roll));
        shape.addProperty("scale", scale);
        shape.addProperty("distance", renderDistance);
        shape.add("text", ComponentSerialization.CODEC.encodeStart(JsonOps.INSTANCE, text).getOrThrow());
        shape.addProperty("line_gap", lineGap);
        shape.addProperty("background", background);
        shape.addProperty("depth_test", depthTest);
        shape.addProperty("backface", backfaceVisible);
        shape.addProperty("text_backface", textBackfaceVisible);
        shape.addProperty("use_rotation", useRotation);
        return shape;
    }

    private static ShownText decode(JsonObject shape) {
        JsonArray at = shape.getAsJsonArray("at");
        JsonArray rotation = shape.getAsJsonArray("rotation");
        Component text = ComponentSerialization.CODEC.parse(JsonOps.INSTANCE, shape.get("text")).result()
            .orElse(Component.empty());
        return new ShownText(shape.get("id").getAsInt(),
            new Vec3(at.get(0).getAsDouble(), at.get(1).getAsDouble(), at.get(2).getAsDouble()),
            shape.get("entity").getAsInt(), shape.get("colour").getAsInt(), rotation.get(0).getAsFloat(),
            rotation.get(1).getAsFloat(), rotation.get(2).getAsFloat(), shape.get("scale").getAsFloat(),
            shape.get("distance").getAsDouble(), text, shape.get("line_gap").getAsFloat(),
            shape.get("background").getAsInt(),
            shape.get("depth_test").getAsBoolean(), shape.get("backface").getAsBoolean(),
            shape.get("text_backface").getAsBoolean(), shape.get("use_rotation").getAsBoolean());
    }

    private static JsonElement triple(double first, double second, double third) {
        JsonArray triple = new JsonArray();
        triple.add(first);
        triple.add(second);
        triple.add(third);
        return triple;
    }
}
