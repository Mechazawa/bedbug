package at.ioexception.mcaddon.script.surface;

import at.ioexception.mcaddon.platform.Platform;
import at.ioexception.mcaddon.script.ScriptCoverage;
import at.ioexception.mcaddon.server.PackCommand;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.scores.Objective;
import org.graalvm.polyglot.HostAccess;

import java.util.Locale;

/**
 * What `world.scoreboard` answers with. Reads go through the game's own objects; writes go through
 * the command, whose spelling has not changed across the supported versions where the score API has.
 */
public final class Scoreboards extends Surface {
    public Scoreboards(MinecraftServer server, ScriptCoverage coverage) {
        super(server, coverage);
    }


    @HostAccess.Export
    public String[] objectives() {
        return server.getScoreboard().getObjectiveNames().toArray(String[]::new);
    }

    @HostAccess.Export
    public boolean hasObjective(String objective) {
        return server.getScoreboard().getObjective(objective) != null;
    }

    @HostAccess.Export
    public String displayName(String objective) {
        Objective found = server.getScoreboard().getObjective(objective);
        return found == null ? null : found.getDisplayName().getString();
    }

    @HostAccess.Export
    public void addObjective(String objective, String displayName) {
        run(server.createCommandSourceStack(), "scoreboard objectives add " + objective + " dummy "
            + (displayName == null || displayName.isBlank() ? objective : displayName));
    }

    @HostAccess.Export
    public void removeObjective(String objective) {
        run(server.createCommandSourceStack(), "scoreboard objectives remove " + objective);
    }

    @HostAccess.Export
    public Integer score(String objective, String participant) {
        Objective found = server.getScoreboard().getObjective(objective);
        return found == null ? null : Platform.score(server.getScoreboard(), found, participant);
    }

    @HostAccess.Export
    public void setScore(String objective, String participant, int value) {
        run(server.createCommandSourceStack(),
            "scoreboard players set " + participant + " " + objective + " " + value);
    }

    @HostAccess.Export
    public void removeParticipant(String objective, String participant) {
        run(server.createCommandSourceStack(),
            "scoreboard players reset " + participant + " " + objective);
    }

    @HostAccess.Export
    public String[] participants() {
        return Platform.scoreboardParticipants(server.getScoreboard());
    }

    /**
     * Where a scoreboard objective is shown: the sidebar, the player list, or under a name.
     *
     * Bedrock capitalised these names in its 2.0 break, so both spellings are read.
     */
    @HostAccess.Export
    public void setDisplaySlot(String slot, String objective) {
        String java = javaDisplaySlot(slot);
        if (java == null) {
            unsupported("Scoreboard display slot " + slot);
            return;
        }
        run(server.createCommandSourceStack(), objective == null || objective.isBlank()
            ? "scoreboard objectives setdisplay " + java
            : "scoreboard objectives setdisplay " + java + " " + objective);
    }

    /** The objective a slot currently shows, or null when the slot names nothing or is empty. */
    @HostAccess.Export
    public String objectiveAtDisplaySlot(String slot) {
        String java = javaDisplaySlot(slot);
        if (java == null) {
            unsupported("Scoreboard display slot " + slot);
            return null;
        }
        Objective shown = displayedObjective(java);
        return shown == null ? null : shown.getName();
    }

    /** A display slot became an enum of its own in 1.21; before that it was an index. */
    private Objective displayedObjective(String java) {
        //? if >=1.21 {
        net.minecraft.world.scores.DisplaySlot slot =
            net.minecraft.world.scores.DisplaySlot.CODEC.byName(java);
        return slot == null ? null : server.getScoreboard().getDisplayObjective(slot);
        //?} else {
        /*int slot = net.minecraft.world.scores.Scoreboard.getDisplaySlotByName(java);
        return slot < 0 ? null : server.getScoreboard().getDisplayObjective(slot);
        *///?}
    }

    private static String javaDisplaySlot(String slot) {
        return switch (slot == null ? "" : slot.toLowerCase(Locale.ROOT)) {
            case "list" -> "list";
            case "belowname" -> "below_name";
            case "sidebar" -> "sidebar";
            default -> null;
        };
    }

    /** A line this surface built in Java's dialect. */
    private int run(CommandSourceStack source, String command) {
        return PackCommand.java(command).run(source, coverage);
    }
}
