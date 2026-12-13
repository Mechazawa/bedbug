package at.ioexception.mcaddon.script.surface;

import at.ioexception.mcaddon.platform.Platform;
import at.ioexception.mcaddon.script.ScriptCoverage;
import at.ioexception.mcaddon.server.PackCommand;
import at.ioexception.mcaddon.structure.McStructure;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.Identifier;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import org.graalvm.polyglot.HostAccess;

/** What `world.structureManager` answers with: the structures the world holds, saved and placed. */
public final class Structures extends Surface {
    public Structures(MinecraftServer server, ScriptCoverage coverage) {
        super(server, coverage);
    }

    /**
     * Places a saved structure, through the command rather than the template manager.
     *
     * `/place template` takes the same arguments on every supported version, where the manager's own
     * API does not, and a pack placing a structure is rare enough that parsing costs nothing.
     */
    @HostAccess.Export
    public boolean place(String dimension, String structure, int x, int y, int z,
        String rotation, String mirror) {
        ServerLevel level = level(dimension);
        if (level == null) return false;

        String placed = "place template " + McStructure.javaName(structure) + " " + x + " " + y + " " + z
            + " " + javaRotation(rotation) + " " + javaMirror(mirror);
        return run(server.createCommandSourceStack().withLevel(level), placed) > 0;
    }

    /**
     * Saves a region of the world as a structure a script can place again.
     *
     * The size is measured from the corner the pack gave, the way Bedrock measures it, and entities
     * are left out because Bedrock's own default leaves them out.
     */
    @HostAccess.Export
    public boolean save(String dimension, String structure, int x, int y, int z,
        int width, int height, int depth) {
        ServerLevel level = level(dimension);
        Identifier id = structureId(structure);
        if (level == null || id == null) return false;

        Platform.storeTemplate(Platform.structureTemplates(server), id, Platform.captured(level,
            new BlockPos(x, y, z), new net.minecraft.core.Vec3i(width, height, depth), false));
        return Platform.structureTemplates(server).save(id);
    }

    /** The id a structure name a script passes means, read the way Bedrock reads it. */
    private static Identifier structureId(String structure) {
        return structure == null ? null : Identifier.tryParse(McStructure.javaName(structure));
    }

    @HostAccess.Export
    public int[] size(String structure) {
        Identifier id = structureId(structure);
        if (id == null) return new int[] {0, 0, 0};

        return Platform.structureTemplates(server).get(id)
            .map(template -> new int[] {template.getSize().getX(), template.getSize().getY(),
                template.getSize().getZ()})
            .orElse(new int[] {0, 0, 0});
    }

    /** Every structure the world holds, whether a data pack shipped it or a script saved it. */
    @HostAccess.Export
    public String[] ids() {
        return Platform.structureTemplates(server).listTemplates().map(Identifier::toString).toArray(String[]::new);
    }

    @HostAccess.Export
    public boolean exists(String structure) {
        Identifier id = structureId(structure);
        return id != null && Platform.structureTemplates(server).get(id).isPresent();
    }

    /** Writes a structure the world was holding in memory out to disk, under the id it has. */
    @HostAccess.Export
    public boolean saveToWorld(String structure) {
        Identifier id = structureId(structure);
        return id != null && Platform.structureTemplates(server).save(id);
    }

    /** False when the id named nothing, which is the answer Bedrock gives for a delete that missed. */
    @HostAccess.Export
    public boolean delete(String structure) {
        if (!exists(structure)) return false;
        Platform.structureTemplates(server).remove(structureId(structure));
        return true;
    }

    private static String javaRotation(String bedrock) {
        return switch (bedrock == null ? "None" : bedrock) {
            case "Rotate90" -> "clockwise_90";
            case "Rotate180" -> "180";
            case "Rotate270" -> "counterclockwise_90";
            default -> "none";
        };
    }

    private static String javaMirror(String bedrock) {
        return switch (bedrock == null ? "None" : bedrock) {
            case "X" -> "front_back";
            case "Z" -> "left_right";
            default -> "none";
        };
    }

    /** A line this surface built in Java's dialect. */
    private int run(CommandSourceStack source, String command) {
        return PackCommand.java(command).run(source, coverage);
    }
}
