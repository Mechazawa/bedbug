package at.ioexception.mcaddon.server;

import at.ioexception.mcaddon.pack.GapReport;
import at.ioexception.mcaddon.platform.PlatformCommands;
import at.ioexception.mcaddon.state.AddonState;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.mojang.brigadier.Command;
import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.arguments.IntegerArgumentType;
import com.mojang.brigadier.context.CommandContext;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.commands.arguments.IdentifierArgument;
import net.minecraft.commands.arguments.coordinates.BlockPosArgument;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.ChunkPos;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.function.Predicate;

/**
 * Bedrock's `schedule on_area_loaded`, which runs a function once every chunk of an area is loaded
 * with its entities.
 *
 * Java's `schedule` waits for a time and has no form waiting for chunks, but whether a chunk and its
 * entities are loaded is a question Java answers, so each waiting function is asked about every
 * server tick and run as the server in the area's dimension once its area answers yes. Bedrock's
 * delay forms are Java's own `schedule function` and `schedule clear`, which this tree's `schedule`
 * holds beside the waiting forms. What is waiting is kept beside the world, so a restart keeps it.
 */
public final class AreaSchedules {
    private static final String SECTION = "areaSchedules";

    private final List<Waiting> waiting = new ArrayList<>();

    /** A function waiting on the chunks of one area, and the ticking area it was named by, if any. */
    record Waiting(String dimension, Set<Long> chunks, String function, String area) {
        boolean loaded(ServerLevel level) {
            return chunks.stream().allMatch(chunk -> level.hasChunk(ChunkPos.getX(chunk), ChunkPos.getZ(chunk))
                && level.areEntitiesLoaded(chunk));
        }

        JsonObject encode() {
            JsonObject json = new JsonObject();
            json.addProperty("dimension", dimension);
            json.addProperty("function", function);
            if (area != null) json.addProperty("area", area);
            JsonArray held = new JsonArray();
            chunks.forEach(held::add);
            json.add("chunks", held);
            return json;
        }

        static Waiting decode(JsonObject json) {
            Set<Long> chunks = new LinkedHashSet<>();
            json.getAsJsonArray("chunks").forEach(chunk -> chunks.add(chunk.getAsLong()));
            return new Waiting(json.get("dimension").getAsString(), chunks, json.get("function").getAsString(),
                json.has("area") ? json.get("area").getAsString() : null);
        }
    }

    AreaSchedules() {
    }

    private AddonState state;

    void load(AddonState state) {
        this.state = state;
        JsonElement saved = state == null ? null : state.section(SECTION);
        if (saved != null && saved.isJsonArray()) {
            saved.getAsJsonArray().forEach(entry -> waiting.add(Waiting.decode(entry.getAsJsonObject())));
        }
    }

    /** Runs every waiting function whose area has loaded. */
    void tick(MinecraftServer server) {
        if (waiting.isEmpty()) return;

        List<Waiting> ready = waiting.stream().filter(entry -> {
            ServerLevel level = TickingAreas.levelOf(server, entry.dimension());
            return level != null && entry.loaded(level);
        }).toList();
        if (ready.isEmpty()) return;

        waiting.removeAll(ready);
        save();
        ready.forEach(entry -> PackCommand.java("function " + entry.function()).run(
            server.createCommandSourceStack().withLevel(TickingAreas.levelOf(server, entry.dimension())),
            GapReport.SHARED));
    }

    /**
     * `schedule on_area_loaded add <from> <to>|circle <center> <radius>|tickingarea <name> <function>`
     * and `schedule on_area_loaded clear tickingarea <name> [function]|function <function>`.
     */
    public static void registerCommand(CommandDispatcher<CommandSourceStack> dispatcher) {
        Command<CommandSourceStack> add = command -> ServerSession.of(command.getSource()).areaSchedules.add(command);
        Command<CommandSourceStack> clear = command -> ServerSession.of(command.getSource()).areaSchedules
            .clear(command);
        dispatcher.register(Commands.literal("schedule")
            .requires(PlatformCommands.requiring(1))
            .then(Commands.literal("on_area_loaded")
                .then(Commands.literal("add")
                    .then(BedrockTree.argument("from", BlockPosArgument.blockPos())
                        .then(BedrockTree.argument("to", BlockPosArgument.blockPos())
                            .then(BedrockTree.argument("function", IdentifierArgument.id())
                                .executes(add))))
                    .then(Commands.literal("circle")
                        .then(BedrockTree.argument("center", BlockPosArgument.blockPos())
                            .then(BedrockTree.argument("radius", IntegerArgumentType.integer(0))
                                .then(BedrockTree.argument("function", IdentifierArgument.id())
                                    .executes(add)))))
                    .then(Commands.literal("tickingarea")
                        .then(BedrockTree.argument("name", BasicString.basicString())
                            .then(BedrockTree.argument("function", IdentifierArgument.id())
                                .executes(add)))))
                .then(Commands.literal("clear")
                    .then(Commands.literal("tickingarea")
                        .then(BedrockTree.argument("name", BasicString.basicString())
                            .executes(clear)
                            .then(BedrockTree.argument("function", IdentifierArgument.id())
                                .executes(clear))))
                    .then(Commands.literal("function")
                        .then(BedrockTree.argument("function", IdentifierArgument.id())
                            .executes(clear))))));
    }

    private int add(CommandContext<CommandSourceStack> command) throws CommandSyntaxException {
        String function = IdentifierArgument.getId(command, "function").toString();
        if (command.getSource().getServer().getFunctions()
            .get(IdentifierArgument.getId(command, "function")).isEmpty()) {
            return failed(command, "There is no function called " + function + ".");
        }

        ServerLevel level = command.getSource().getLevel();
        Set<Long> chunks;
        String area = null;
        String dimension = TickingAreas.dimension(level);
        if (BedrockCommands.given(command, "name")) {
            area = BasicString.get(command, "name");
            TickingAreas.Area named = ServerSession.of(command.getSource()).tickingAreas.named(area);
            if (named == null) return failed(command, "There is no ticking area called " + area + ".");
            chunks = new LinkedHashSet<>(named.chunks());
            dimension = named.dimension();
        } else if (BedrockCommands.given(command, "center")) {
            BlockPos center = BlockPosArgument.getBlockPos(command, "center");
            int radius = IntegerArgumentType.getInteger(command, "radius");
            chunks = TickingAreas.chunksAround(center, radius);
        } else {
            BlockPos from = BlockPosArgument.getBlockPos(command, "from");
            BlockPos to = BlockPosArgument.getBlockPos(command, "to");
            chunks = TickingAreas.chunksBetween(from, to);
        }

        waiting.add(new Waiting(dimension, chunks, function, area));
        save();
        command.getSource().sendSuccess(() -> Component.literal(function + " waits for "
            + chunks.size() + " chunk(s) to load."), true);
        return 1;
    }

    private int clear(CommandContext<CommandSourceStack> command) throws CommandSyntaxException {
        String area = BedrockCommands.given(command, "name") ? BasicString.get(command, "name") : null;
        String function = BedrockCommands.given(command, "function")
            ? IdentifierArgument.getId(command, "function").toString() : null;
        Predicate<Waiting> picked = entry -> (area == null || area.equals(entry.area()))
            && (function == null || function.equals(entry.function()));

        int before = waiting.size();
        waiting.removeIf(picked);
        int cleared = before - waiting.size();
        if (cleared == 0) return failed(command, "Nothing waiting matches.");
        save();
        return cleared;
    }

    private void save() {
        if (state == null) return;
        JsonArray saved = new JsonArray();
        waiting.forEach(entry -> saved.add(entry.encode()));
        state.setSection(SECTION, saved);
    }

    private static int failed(CommandContext<CommandSourceStack> command, String why) {
        command.getSource().sendFailure(Component.literal(why));
        return 0;
    }
}
