package at.ioexception.mcaddon.script.surface;

import at.ioexception.mcaddon.convert.BedrockBlockNames;
import at.ioexception.mcaddon.platform.Platform;
import at.ioexception.mcaddon.registry.AddonBlocks;
import at.ioexception.mcaddon.registry.AddonItems;
import at.ioexception.mcaddon.script.ScriptCoverage;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.google.gson.JsonPrimitive;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.item.DyeColor;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.entity.SignBlockEntity;
import net.minecraft.world.level.block.entity.SignText;
//? if >=26.3 {
/*import net.minecraft.world.level.block.entity.SignTextSlot;
*///?}
import net.minecraft.world.level.block.piston.PistonBaseBlock;
import net.minecraft.world.level.block.piston.PistonMovingBlockEntity;
import net.minecraft.world.level.block.piston.PistonStructureResolver;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.block.state.properties.BooleanProperty;
import net.minecraft.world.level.block.state.properties.IntegerProperty;
import net.minecraft.world.level.block.state.properties.Property;
import net.minecraft.world.level.material.MapColor;
import org.graalvm.polyglot.HostAccess;

import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * Blocks, block permutations, the components a block carries and the two catalogues a pack looks a
 * block up in.
 *
 * A permutation crosses the boundary as a type id and a JSON object of states, and every state value
 * keeps its Bedrock type: a boolean property reads back as a boolean and a numbered one as a number,
 * so a pack comparing `{ open: true }` matches. Names are the Java property's, with a pack's own
 * state name sanitised the way the block registry sanitised it when the block was built.
 */
public final class Blocks extends Surface {
    private String stateTypes;

    public Blocks(MinecraftServer server, ScriptCoverage coverage) {
        super(server, coverage);
    }

    /** The block at a position, as the type and states a permutation is rebuilt from. */
    @HostAccess.Export
    public String permutationAt(String dimension, int x, int y, int z) {
        return permutationOf(stateAt(dimension, x, y, z)).toString();
    }

    /** A state as the type and states a permutation is rebuilt from. */
    public static JsonObject permutationOf(BlockState state) {
        JsonObject permutation = new JsonObject();
        permutation.addProperty("typeId", AddonBlocks.identifierOf(state));
        permutation.add("states", statesOf(state));
        return permutation;
    }

    /**
     * The type and states a type id and a partial set of states name, over the block's defaults.
     *
     * Null when this game has no block by that name, which the guest raises as the error Bedrock's
     * `BlockPermutation.resolve` raises.
     */
    @HostAccess.Export
    public String resolve(String typeId, String statesJson) {
        BlockState state = permutation(typeId, statesJson);
        return state == null ? null : permutationOf(state).toString();
    }

    /**
     * Bedrock's spelling of a block name, so a pack writing `dirt` names `minecraft:dirt` and one
     * writing Java's `powered_rail` names `minecraft:golden_rail`.
     */
    @HostAccess.Export
    public String canonicalId(String typeId) {
        BlockState state = permutation(typeId, null);
        return state == null ? null : AddonBlocks.identifierOf(state);
    }

    @HostAccess.Export
    public void setPermutation(String dimension, int x, int y, int z, String typeId, String statesJson) {
        ServerLevel level = level(dimension);
        BlockState state = permutation(typeId, statesJson);
        if (level == null || state == null) return;
        level.setBlockAndUpdate(new BlockPos(x, y, z), state);
    }

    /** True while the position is inside the world and its chunk is loaded. */
    @HostAccess.Export
    public boolean exists(String dimension, int x, int y, int z) {
        ServerLevel level = level(dimension);
        BlockPos position = new BlockPos(x, y, z);
        return level != null && level.isInWorldBounds(position) && level.hasChunkAt(position);
    }

    @HostAccess.Export
    public boolean isSolid(String dimension, int x, int y, int z) {
        return stateAt(dimension, x, y, z).isSolid();
    }

    @HostAccess.Export
    public boolean isWaterlogged(String dimension, int x, int y, int z) {
        BlockState state = stateAt(dimension, x, y, z);
        return state.hasProperty(BlockStateProperties.WATERLOGGED)
            && state.getValue(BlockStateProperties.WATERLOGGED);
    }

    @HostAccess.Export
    public void setWaterlogged(String dimension, int x, int y, int z, boolean waterlogged) {
        ServerLevel level = level(dimension);
        if (level == null) return;

        BlockPos position = new BlockPos(x, y, z);
        BlockState state = level.getBlockState(position);
        if (!state.hasProperty(BlockStateProperties.WATERLOGGED)) {
            unsupported("Block.setWaterlogged on " + AddonBlocks.identifierOf(state));
            return;
        }
        level.setBlockAndUpdate(position, state.setValue(BlockStateProperties.WATERLOGGED, waterlogged));
    }

    /** The strongest signal reaching the position, and null where nothing can power it. */
    @HostAccess.Export
    public Integer redstonePower(String dimension, int x, int y, int z) {
        ServerLevel level = level(dimension);
        return level == null ? null : level.getBestNeighborSignal(new BlockPos(x, y, z));
    }

    /**
     * Whether a type could be placed against a face of the block at a position.
     *
     * The face names where it would go, so a null face means the position itself. Both halves of
     * Java's answer are needed: what is there has to give way, and what arrives has to survive.
     */
    @HostAccess.Export
    public boolean canPlace(String dimension, int x, int y, int z, String typeId, String statesJson, String face) {
        ServerLevel level = level(dimension);
        BlockState placed = permutation(typeId, statesJson);
        if (level == null || placed == null) return false;

        Direction side = direction(face);
        if (face != null && side == null) {
            unsupported("Block.canPlace facing " + face);
            return false;
        }

        BlockPos target = side == null ? new BlockPos(x, y, z) : new BlockPos(x, y, z).relative(side);
        return level.getBlockState(target).canBeReplaced()
            && placed.canSurvive(level, target);
    }

    /** Whether a liquid can be placed over the type, which in Java is the waterlogged state. */
    @HostAccess.Export
    public boolean canContainLiquid(String typeId) {
        BlockState state = permutation(typeId, null);
        return state != null && state.hasProperty(BlockStateProperties.WATERLOGGED);
    }

    /**
     * Whether liquid flowing in takes the space and leaves the block as an item on the floor.
     *
     * Java breaks such a block and drops it in one step, so this is the answer to both of Bedrock's
     * questions about a block liquid reaches. A block the liquid can sit inside keeps its place, and
     * that is the waterlogged state.
     */
    @HostAccess.Export
    public boolean destroyedByLiquid(String typeId, String statesJson) {
        BlockState state = permutation(typeId, statesJson);
        return state != null && !state.isAir() && !Platform.blocksMotion(state)
            && !state.hasProperty(BlockStateProperties.WATERLOGGED);
    }

    /** Whether liquid stops at the type, which in Java is a block a fluid cannot occupy. */
    @HostAccess.Export
    public boolean isLiquidBlocking(String typeId, String statesJson) {
        BlockState state = permutation(typeId, statesJson);
        return state != null && Platform.blocksMotion(state)
            && !state.hasProperty(BlockStateProperties.WATERLOGGED);
    }

    /** Whether liquid arriving at a face gets in, which a face solid enough to build on stops. */
    @HostAccess.Export
    public boolean liquidCanFlowFrom(String dimension, int x, int y, int z, String face) {
        ServerLevel level = level(dimension);
        Direction side = direction(face);
        if (level == null || side == null) return false;

        BlockPos position = new BlockPos(x, y, z);
        return !level.getBlockState(position).isFaceSturdy(level, position, side);
    }

    /**
     * The tags the block is in, as a pack spells them: Java's own names, without the namespace.
     *
     * Bedrock writes a tag as a bare word, so `minecraft:stairs` is handed over as `stairs` and a
     * pack asking `hasTag("stairs")` is answered. A tag a data pack added keeps its namespace, which
     * is the only spelling that tells two of those apart.
     */
    @HostAccess.Export
    public String[] tags(String typeId) {
        Block block = block(typeId);
        return block == null ? new String[0] : block.builtInRegistryHolder().tags()
            .map(tag -> tagName(tag.location()))
            .toArray(String[]::new);
    }

    /** The item the block is picked up as, and null for one nothing can hold. */
    @HostAccess.Export
    public String itemId(String typeId) {
        Block block = block(typeId);
        Item item = block == null ? Items.AIR : block.asItem();
        return item == Items.AIR ? null : AddonItems.identifierOf(item);
    }

    @HostAccess.Export
    public String localizationKey(String typeId) {
        Block block = block(typeId);
        return block == null ? null : block.getDescriptionId();
    }

    /**
     * Every block type under Bedrock's ids, which counts as a type of its own each state Bedrock
     * gives an id: a lit furnace, a double slab, a powered repeater.
     */
    @HostAccess.Export
    public String[] typeIds() {
        return BuiltInRegistries.BLOCK.stream()
            .flatMap(block -> block.getStateDefinition().getPossibleStates().stream())
            .map(AddonBlocks::identifierOf)
            .distinct()
            .toArray(String[]::new);
    }

    /** How a piston treats the block, under Bedrock's names for the two answers. */
    @HostAccess.Export
    public String movement(String dimension, int x, int y, int z) {
        BlockState state = stateAt(dimension, x, y, z);
        JsonObject component = new JsonObject();
        net.minecraft.world.level.material.PushReaction reaction = state.getPistonPushReaction();
        component.addProperty("movementType", reaction == Platform.PUSH_PULL ? "PushPull"
            : reaction == Platform.POPPED ? "Popped"
            : reaction == Platform.PUSH_ONLY ? "Push"
            : "Immovable");
        component.addProperty("stickyType", sticky(state.getBlock()) ? "Same" : "None");
        return component.toString();
    }

    /** Both sides of a sign and whether it is waxed, and null for a block that is not a sign. */
    @HostAccess.Export
    public String sign(String dimension, int x, int y, int z) {
        SignBlockEntity sign = signAt(dimension, x, y, z);
        if (sign == null) return null;

        JsonObject component = new JsonObject();
        component.addProperty("isWaxed", sign.isWaxed());
        //? if >=26.3 {
        /*component.add("front", signSide(sign.getText(SignTextSlot.FRONT)));
        component.add("back", signSide(sign.getText(SignTextSlot.BACK)));
        *///?} else {
        component.add("front", signSide(sign.getFrontText()));
        component.add("back", signSide(sign.getBackText()));
        //?}
        return component.toString();
    }

    /** Writes a side of a sign, one line per newline, and drops what is past the fourth line. */
    @HostAccess.Export
    public void setSignText(String dimension, int x, int y, int z, boolean front, String text) {
        SignBlockEntity sign = signAt(dimension, x, y, z);
        if (sign == null) {
            unsupported("BlockSignComponent.setText where there is no sign");
            return;
        }

        String[] lines = (text == null ? "" : text).split("\n", -1);
        //? if >=26.3 {
        /*sign.updateText(existing -> written(existing, lines), front ? SignTextSlot.FRONT : SignTextSlot.BACK);
        *///?} else {
        sign.updateText(existing -> written(existing, lines), front);
        //?}
    }

    @HostAccess.Export
    public void setSignDye(String dimension, int x, int y, int z, boolean front, String colour) {
        SignBlockEntity sign = signAt(dimension, x, y, z);
        if (sign == null) return;

        DyeColor dye = javaDye(colour);
        //? if >=26.3 {
        /*sign.updateText(text -> text.withColor(dye), front ? SignTextSlot.FRONT : SignTextSlot.BACK);
        *///?} else {
        sign.updateText(text -> text.setColor(dye), front);
        //?}
    }

    @HostAccess.Export
    public void setSignWaxed(String dimension, int x, int y, int z, boolean waxed) {
        SignBlockEntity sign = signAt(dimension, x, y, z);
        if (sign != null) sign.setWaxed(waxed);
    }

    /**
     * A piston's arm and the blocks it carries, and null for a block that is not a piston.
     *
     * The blocks are the ones the arm would take with it from where it stands, which while it moves
     * is what it has hold of.
     */
    @HostAccess.Export
    public String piston(String dimension, int x, int y, int z) {
        ServerLevel level = level(dimension);
        if (level == null) return null;

        BlockPos position = new BlockPos(x, y, z);
        BlockState state = level.getBlockState(position);
        if (!(state.getBlock() instanceof PistonBaseBlock)) return null;

        Direction facing = state.getValue(BlockStateProperties.FACING);
        boolean extended = state.getValue(PistonBaseBlock.EXTENDED);
        Boolean extending = arm(level, position.relative(facing));

        JsonObject component = new JsonObject();
        component.addProperty("isMoving", extending != null);
        component.addProperty("state", pistonState(extended, extending));
        component.add("attached", pushed(level, position, facing, extended));
        return component.toString();
    }

    /** The colour the block draws on a map, in the channels Bedrock reads a colour as. */
    @HostAccess.Export
    public String mapColour(String dimension, int x, int y, int z) {
        ServerLevel level = level(dimension);
        if (level == null) return null;

        BlockPos position = new BlockPos(x, y, z);
        MapColor colour = level.getBlockState(position).getMapColor(level, position);
        if (colour == MapColor.NONE) return null;

        JsonObject component = new JsonObject();
        component.addProperty("red", (colour.col >> 16 & 0xFF) / 255f);
        component.addProperty("green", (colour.col >> 8 & 0xFF) / 255f);
        component.addProperty("blue", (colour.col & 0xFF) / 255f);
        component.addProperty("alpha", 1f);
        return component.toString();
    }

    /**
     * What a note block plays off this block from either side, under Bedrock's names.
     *
     * `up` is the face a note block standing on the block touches and `down` the one under a note
     * block. Java plays a block under a note block from the instrument the block carries, and plays
     * one above it only when that instrument is a mob head's, in which case the head's own face
     * below plays the harp. A face that plays nothing reads as `note.none`.
     */
    @HostAccess.Export
    public String instrument(String dimension, int x, int y, int z) {
        net.minecraft.world.level.block.state.properties.NoteBlockInstrument carried =
            stateAt(dimension, x, y, z).instrument();
        String own = at.ioexception.mcaddon.block.BlockComponents.instrumentName(carried);
        boolean head = carried.worksAboveNoteBlock();

        JsonObject faces = new JsonObject();
        faces.addProperty("up", head ? at.ioexception.mcaddon.block.BlockComponents.instrumentName(
            net.minecraft.world.level.block.state.properties.NoteBlockInstrument.HARP) : own);
        faces.addProperty("down", head ? own : at.ioexception.mcaddon.block.BlockComponents.NO_INSTRUMENT);
        return faces.toString();
    }

    /** Plays the sound one face's instrument makes, at the block, which `note.none` makes none of. */
    @HostAccess.Export
    public void playInstrument(String dimension, int x, int y, int z, String face, double volume,
        double pitch) {
        ServerLevel level = level(dimension);
        if (level == null) return;

        BlockPos position = new BlockPos(x, y, z);
        net.minecraft.world.level.block.state.properties.NoteBlockInstrument carried =
            level.getBlockState(position).instrument();
        boolean up = "Up".equals(face);
        net.minecraft.world.level.block.state.properties.NoteBlockInstrument played =
            carried.worksAboveNoteBlock() != up ? carried
                : up ? net.minecraft.world.level.block.state.properties.NoteBlockInstrument.HARP : null;
        if (played == null) return;

        level.playSound(null, position, played.getSoundEvent().value(),
            net.minecraft.sounds.SoundSource.RECORDS, (float) volume, (float) pitch);
    }

    /**
     * Whether the block dampens or occludes vibrations, which `minecraft:vibration_properties` puts
     * the block in Java's tags for, and null for a block that does neither.
     */
    @HostAccess.Export
    public String vibrationProperties(String dimension, int x, int y, int z) {
        ServerLevel level = level(dimension);
        if (level == null) return null;

        BlockState state = level.getBlockState(new BlockPos(x, y, z));
        boolean dampens = state.is(net.minecraft.tags.BlockTags.DAMPENS_VIBRATIONS);
        boolean occludes = state.is(net.minecraft.tags.BlockTags.OCCLUDES_VIBRATION_SIGNALS);
        if (!dampens && !occludes) return null;

        JsonObject component = new JsonObject();
        component.addProperty("dampens", dampens);
        component.addProperty("occludes", occludes);
        return component.toString();
    }

    /** What the block feeds the redstone around it, and null for a block that powers nothing. */
    @HostAccess.Export
    public String redstoneProducer(String dimension, int x, int y, int z) {
        ServerLevel level = level(dimension);
        if (level == null) return null;

        BlockPos position = new BlockPos(x, y, z);
        BlockState state = level.getBlockState(position);
        if (!state.isSignalSource()) return null;

        JsonArray connected = new JsonArray();
        String strongest = null;
        int power = 0;
        for (Direction side : Direction.values()) {
            int signal = state.getSignal(level, position, side);
            power = Math.max(power, signal);
            if (signal > 0) connected.add(bedrockFace(side));
            if (strongest == null && state.getDirectSignal(level, position, side) > 0) {
                strongest = bedrockFace(side);
            }
        }

        JsonObject component = new JsonObject();
        component.addProperty("power", power);
        component.add("connectedFaces", connected);
        component.addProperty("stronglyPoweredFace", strongest);
        return component.toString();
    }

    /**
     * Every state any block declares, with the values it accepts.
     *
     * Java has no registry of properties, so the catalogue is the union over every block, and two
     * blocks naming one state differently (`facing` on stairs and on a hopper) contribute both sets.
     * Built once: the answer only changes when the block registry does, and that is frozen by now.
     */
    @HostAccess.Export
    public String stateTypes() {
        if (stateTypes != null) return stateTypes;

        Map<String, Set<JsonElement>> values = new LinkedHashMap<>();
        for (Block block : BuiltInRegistries.BLOCK) {
            for (Property<?> property : block.getStateDefinition().getProperties()) {
                values.computeIfAbsent(property.getName(), name -> new LinkedHashSet<>())
                    .addAll(possibleValues(property));
            }
        }

        JsonArray catalogue = new JsonArray();
        values.forEach((name, valid) -> {
            JsonObject type = new JsonObject();
            type.addProperty("id", name);
            JsonArray listed = new JsonArray();
            valid.forEach(listed::add);
            type.add("validValues", listed);
            catalogue.add(type);
        });
        stateTypes = catalogue.toString();
        return stateTypes;
    }

    // Loot

    /**
     * What breaking this block would drop, without breaking it.
     *
     * Rolled through the block's own loot table, so the answer is the real one: the tool counts, its
     * enchantments count, and a block that only drops itself under silk touch answers accordingly.
     * Null when nothing is at that position to break.
     */
    @HostAccess.Export
    public String dropsAt(String dimension, int x, int y, int z, String toolId) {
        ServerLevel level = level(dimension);
        if (level == null) return null;

        BlockPos at = new BlockPos(x, y, z);
        return dropsJson(level, level.getBlockState(at), at, level.getBlockEntity(at), toolId);
    }

    /**
     * The same for a block that is not standing anywhere.
     *
     * The roll still needs a position to name, and the origin stands in. A table that reads its own
     * position is the rare one; every other table answers the same wherever it is rolled.
     */
    @HostAccess.Export
    public String dropsOf(String typeId, String statesJson, String toolId) {
        BlockState state = permutation(typeId, statesJson);
        return state == null ? null
            : dropsJson(server.overworld(), state, BlockPos.ZERO, null, toolId);
    }

    private static String dropsJson(ServerLevel level, BlockState state, BlockPos at,
        net.minecraft.world.level.block.entity.BlockEntity holder, String toolId) {
        Item tool = toolId == null ? null : AddonItems.named(toolId);
        JsonArray dropped = new JsonArray();
        Block.getDrops(state, level, at, holder, null,
                tool == null ? net.minecraft.world.item.ItemStack.EMPTY
                    : new net.minecraft.world.item.ItemStack(tool))
            .forEach(stack -> dropped.add(stackJson(stack)));
        return dropped.toString();
    }

    private static JsonObject stackJson(net.minecraft.world.item.ItemStack stack) {
        JsonObject item = new JsonObject();
        item.addProperty("typeId", AddonItems.identifierOf(stack.getItem()));
        item.addProperty("amount", stack.getCount());
        item.addProperty("damage", stack.getDamageValue());
        item.addProperty("maxDurability", stack.getMaxDamage());
        return item;
    }

    private BlockState stateAt(String dimension, int x, int y, int z) {
        ServerLevel level = level(dimension);
        return level == null ? net.minecraft.world.level.block.Blocks.AIR.defaultBlockState()
            : level.getBlockState(new BlockPos(x, y, z));
    }

    private static Block block(String typeId) {
        return typeId == null ? null : AddonBlocks.named(typeId);
    }

    private static String tagName(Identifier tag) {
        return tag.getNamespace().equals("minecraft") ? tag.getPath() : tag.toString();
    }

    /**
     * The state a type id and a partial set of states name, over the block's defaults, or null for
     * a type no block answers.
     *
     * Either edition's spelling reaches the same state: `minecraft:wool` with `{ color: "red" }` is
     * red wool and `minecraft:lit_furnace` is a furnace with `lit` set. A state is read under the
     * Java property's own name as well as Bedrock's, and the Java name is what a permutation reports.
     */
    private BlockState permutation(String typeId, String statesJson) {
        if (typeId == null) return null;

        JsonObject wanted = JsonParser.parseString(statesJson == null ? "{}" : statesJson).getAsJsonObject();
        Map<String, String> states = new LinkedHashMap<>();
        for (String name : wanted.keySet()) {
            if (wanted.get(name).isJsonPrimitive()) {
                states.put(name, wanted.get(name).getAsString());
            } else {
                unsupported("BlockPermutation state " + typeId + "[" + name + "]");
            }
        }
        BedrockBlockNames.Resolved resolved = BedrockBlockNames.state(typeId, states);
        if (resolved == null) return null;

        resolved.unread().forEach(detail -> unsupported("BlockPermutation " + detail));
        return resolved.state();
    }

    private static JsonObject statesOf(BlockState state) {
        JsonObject states = new JsonObject();
        for (Property<?> property : state.getProperties()) {
            states.add(property.getName(), stateValue(state, property));
        }
        return states;
    }

    /** Reading a wildcard property's own value needs a method to capture the type in. */
    private static <T extends Comparable<T>> JsonElement stateValue(BlockState state, Property<T> property) {
        return value(property, state.getValue(property));
    }

    private static <T extends Comparable<T>> Set<JsonElement> possibleValues(Property<T> property) {
        Set<JsonElement> values = new LinkedHashSet<>();
        for (T possible : property.getPossibleValues()) values.add(value(property, possible));
        return values;
    }

    /** A state value under the type Bedrock gives it: a flag is a boolean and a count is a number. */
    private static <T extends Comparable<T>> JsonElement value(Property<T> property, T value) {
        String name = property.getName(value);
        if (property instanceof BooleanProperty) return new JsonPrimitive(Boolean.valueOf(name));
        if (property instanceof IntegerProperty) return new JsonPrimitive(Integer.valueOf(name));
        return new JsonPrimitive(name);
    }

    private SignBlockEntity signAt(String dimension, int x, int y, int z) {
        ServerLevel level = level(dimension);
        if (level == null) return null;
        return level.getBlockEntity(new BlockPos(x, y, z)) instanceof SignBlockEntity sign ? sign : null;
    }

    private static JsonObject signSide(SignText text) {
        JsonObject side = new JsonObject();
        side.addProperty("text", lines(text));
        side.addProperty("color", bedrockDye(text.getColor()));
        return side;
    }

    /** A side's four lines as one string, with the empty ones at the end left off. */
    private static String lines(SignText text) {
        //? if >=26.3 {
        /*return text.getMessages(false).stream()
        *///?} else {
        return Arrays.stream(text.getMessages(false))
        //?}
            .map(Component::getString)
            .collect(Collectors.joining("\n"))
            .stripTrailing();
    }

    private static SignText written(SignText text, String[] lines) {
        //? if >=26.3 {
        /*SignText.Mutable written = text.asMutable();
        for (int i = 0; i < SignText.LINES; i++) {
            written.setLine(i, Component.literal(i < lines.length ? lines[i] : ""));
        }
        return written.asImmutable();
        *///?} else {
        SignText written = text;
        for (int i = 0; i < SignText.LINES; i++) {
            written = written.setMessage(i, Component.literal(i < lines.length ? lines[i] : ""));
        }
        return written;
        //?}
    }

    /** Bedrock's spelling of a dye colour, whose names run together and call light grey `Silver`. */
    private static String bedrockDye(DyeColor dye) {
        if (dye == DyeColor.LIGHT_GRAY) return "Silver";
        return Arrays.stream(dye.getName().split("_"))
            .map(word -> Character.toUpperCase(word.charAt(0)) + word.substring(1))
            .collect(Collectors.joining());
    }

    private static DyeColor javaDye(String colour) {
        if (colour == null) return DyeColor.BLACK;
        if (colour.equals("Silver")) return DyeColor.LIGHT_GRAY;

        String name = colour.replaceAll("(?<=.)([A-Z])", "_$1").toLowerCase(Locale.ROOT);
        return DyeColor.byName(name, DyeColor.BLACK);
    }

    /** Whether the arm in front of a piston is moving out, and null while nothing is moving. */
    private static Boolean arm(ServerLevel level, BlockPos head) {
        return level.getBlockEntity(head) instanceof PistonMovingBlockEntity moving && moving.isSourcePiston()
            ? moving.isExtending() : null;
    }

    private static String pistonState(boolean extended, Boolean extending) {
        if (extending != null) return extending ? "Expanding" : "Retracting";
        return extended ? "Expanded" : "Retracted";
    }

    private static JsonArray pushed(ServerLevel level, BlockPos piston, Direction facing, boolean extended) {
        PistonStructureResolver resolver = new PistonStructureResolver(level, piston, facing, !extended);
        JsonArray attached = new JsonArray();
        if (!resolver.resolve()) return attached;

        for (BlockPos position : resolver.getToPush()) {
            JsonArray at = new JsonArray();
            at.add(position.getX());
            at.add(position.getY());
            at.add(position.getZ());
            attached.add(at);
        }
        return attached;
    }

    private static String bedrockFace(Direction side) {
        String name = side.getName();
        return Character.toUpperCase(name.charAt(0)) + name.substring(1);
    }

    private static Direction direction(String face) {
        return face == null ? null : Direction.byName(face.toLowerCase(Locale.ROOT));
    }

    private static boolean sticky(Block block) {
        return block == net.minecraft.world.level.block.Blocks.SLIME_BLOCK
            || block == net.minecraft.world.level.block.Blocks.HONEY_BLOCK;
    }
}
