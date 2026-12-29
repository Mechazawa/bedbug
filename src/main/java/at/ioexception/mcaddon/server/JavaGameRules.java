package at.ioexception.mcaddon.server;

import net.minecraft.server.level.ServerLevel;
//? if >=26 {
import net.minecraft.world.level.gamerules.GameRule;
import net.minecraft.world.level.gamerules.GameRules;
//?}

/** The Java game rule a Bedrock rule name means, read and written the way the running version spells it. */
public final class JavaGameRules {
    private JavaGameRules() {
    }

    /**
     * A game rule, by the name Bedrock calls it, as text.
     *
     * Null for a name Java has nothing that means the same as, such as whether coordinates are
     * shown, which is what lets a pack be told the rule went unanswered instead of reading a
     * default that was never Java's.
     */
    public static String gameRule(net.minecraft.server.MinecraftServer server, String bedrock) {
        //? if >=26 {
        GameRules rules = server.getGameRules();
        if (bedrock.equals("doFireTick")) {
            return String.valueOf(rules.get(GameRules.FIRE_SPREAD_RADIUS_AROUND_PLAYER) != 0);
        }

        GameRule<?> rule = rule(bedrock);
        return rule == null ? null : rules.getAsString(rule);
        //?} else {
        /*net.minecraft.world.level.GameRules rules = server.getGameRules();
        net.minecraft.world.level.GameRules.Key<net.minecraft.world.level.GameRules.BooleanValue> flag =
            flagRule(bedrock);
        if (flag != null) return rules.getRule(flag).serialize();

        net.minecraft.world.level.GameRules.Key<net.minecraft.world.level.GameRules.IntegerValue> count =
            countRule(bedrock);
        return count == null ? null : rules.getRule(count).serialize();
        *///?}
    }

    /**
     * The name Java's own `gamerule` command knows a rule by, or null when Java has no such rule.
     *
     * The two editions agree on which rules exist far more than on what to call them, and 26 renamed
     * Java's own set again, so the name has to be asked for rather than written down.
     */
    public static String gameRuleName(String bedrock) {
        //? if >=26 {
        if (bedrock.equals("doFireTick")) return GameRules.FIRE_SPREAD_RADIUS_AROUND_PLAYER.id();
        if (bedrock.equals("playerWaypoints")) return GameRules.LOCATOR_BAR.id();

        GameRule<?> rule = rule(bedrock);
        return rule == null ? null : rule.id();
        //?} else {
        /*net.minecraft.world.level.GameRules.Key<net.minecraft.world.level.GameRules.BooleanValue> flag =
            flagRule(bedrock);
        if (flag != null) return flag.getId();

        net.minecraft.world.level.GameRules.Key<net.minecraft.world.level.GameRules.IntegerValue> count =
            countRule(bedrock);
        return count == null ? null : count.getId();
        *///?}
    }

    /**
     * The radius Java's own fire rule takes for a Bedrock fire flag, or null where it holds a flag.
     *
     * 26 replaced the rule that switched fire spreading with one naming how far from a player fire
     * spreads at all, so the flag becomes the distance the game ships or none of it.
     */
    public static Integer fireSpreadRadius(boolean spreading) {
        //? if >=26 {
        return spreading ? GameRules.FIRE_SPREAD_RADIUS_AROUND_PLAYER.defaultValue() : 0;
        //?} else {
        /*return null;
        *///?}
    }

    /**
     * The rule that decides whether pillager patrols appear, by the name this version calls it.
     *
     * Bedrock has no game rule for either of these: it switches them through `mobevent`, which is
     * why they are asked for by what they do rather than through the Bedrock name table.
     */
    public static String patrolSpawningRule() {
        //? if >=26 {
        return GameRules.SPAWN_PATROLS.id();
        //?} else {
        /*return net.minecraft.world.level.GameRules.RULE_DO_PATROL_SPAWNING.getId();
        *///?}
    }

    /** The rule that decides whether a wandering trader appears, by the name this version calls it. */
    public static String traderSpawningRule() {
        //? if >=26 {
        return GameRules.SPAWN_WANDERING_TRADERS.id();
        //?} else {
        /*return net.minecraft.world.level.GameRules.RULE_DO_TRADER_SPAWNING.getId();
        *///?}
    }

    /**
     * Writes a game rule, answering whether Java holds one that means the same.
     *
     * Text that does not read as the rule's own type leaves the rule where it was, the way the
     * command does with an argument it cannot parse.
     */
    public static boolean setGameRule(net.minecraft.server.MinecraftServer server, String bedrock,
        String value) {
        //? if >=26 {
        if (bedrock.equals("doFireTick")) {
            server.getGameRules().set(GameRules.FIRE_SPREAD_RADIUS_AROUND_PLAYER,
                Boolean.parseBoolean(value)
                    ? GameRules.FIRE_SPREAD_RADIUS_AROUND_PLAYER.defaultValue() : 0,
                server);
            return true;
        }

        GameRule<?> rule = rule(bedrock);
        if (rule == null) return false;
        assign(server, rule, value);
        return true;
        //?} else {
        /*net.minecraft.world.level.GameRules rules = server.getGameRules();
        net.minecraft.world.level.GameRules.Key<net.minecraft.world.level.GameRules.BooleanValue> flag =
            flagRule(bedrock);
        if (flag != null) {
            rules.getRule(flag).set(Boolean.parseBoolean(value), server);
            return true;
        }

        net.minecraft.world.level.GameRules.Key<net.minecraft.world.level.GameRules.IntegerValue> count =
            countRule(bedrock);
        if (count == null) return false;

        Integer parsed = whole(value);
        if (parsed != null) rules.getRule(count).set(parsed, server);
        return true;
        *///?}
    }

    //? if >=26 {
    /**
     * The Java rule a Bedrock rule name means.
     *
     * Bedrock's fire rule is absent because 26 turned it into a radius, which the two callers
     * handle themselves. The rest are named apart from their Bedrock spelling often enough that the
     * table is written out rather than derived.
     */
    private static GameRule<?> rule(String bedrock) {
        return switch (bedrock) {
            case "commandBlockOutput" -> GameRules.COMMAND_BLOCK_OUTPUT;
            case "commandBlocksEnabled" -> GameRules.COMMAND_BLOCKS_WORK;
            case "doDayLightCycle" -> GameRules.ADVANCE_TIME;
            case "doEntityDrops" -> GameRules.ENTITY_DROPS;
            case "doImmediateRespawn" -> GameRules.IMMEDIATE_RESPAWN;
            case "doInsomnia" -> GameRules.SPAWN_PHANTOMS;
            case "doLimitedCrafting" -> GameRules.LIMITED_CRAFTING;
            case "doMobLoot" -> GameRules.MOB_DROPS;
            case "doMobSpawning" -> GameRules.SPAWN_MOBS;
            case "doTileDrops" -> GameRules.BLOCK_DROPS;
            case "doWeatherCycle" -> GameRules.ADVANCE_WEATHER;
            case "drowningDamage" -> GameRules.DROWNING_DAMAGE;
            case "fallDamage" -> GameRules.FALL_DAMAGE;
            case "fireDamage" -> GameRules.FIRE_DAMAGE;
            case "freezeDamage" -> GameRules.FREEZE_DAMAGE;
            case "keepInventory" -> GameRules.KEEP_INVENTORY;
            case "maxCommandChainLength" -> GameRules.MAX_COMMAND_SEQUENCE_LENGTH;
            case "mobGriefing" -> GameRules.MOB_GRIEFING;
            case "naturalRegeneration" -> GameRules.NATURAL_HEALTH_REGENERATION;
            case "playersSleepingPercentage" -> GameRules.PLAYERS_SLEEPING_PERCENTAGE;
            case "projectilesCanBreakBlocks" -> GameRules.PROJECTILES_CAN_BREAK_BLOCKS;
            case "pvp" -> GameRules.PVP;
            case "randomTickSpeed" -> GameRules.RANDOM_TICK_SPEED;
            case "sendCommandFeedback" -> GameRules.SEND_COMMAND_FEEDBACK;
            case "showDeathMessages" -> GameRules.SHOW_DEATH_MESSAGES;
            case "spawnRadius" -> GameRules.RESPAWN_RADIUS;
            case "tntExplodes" -> GameRules.TNT_EXPLODES;
            case "tntExplosionDropDecay" -> GameRules.TNT_EXPLOSION_DROP_DECAY;
            default -> null;
        };
    }

    /** Reads text as the rule's own value type, leaving the rule alone when it does not read. */
    private static <T> void assign(net.minecraft.server.MinecraftServer server, GameRule<T> rule,
        String value) {
        rule.deserialize(value).result()
            .ifPresent(parsed -> server.getGameRules().set(rule, parsed, server));
    }
    //?}

    //? if <26 {
    /*// The Java rule a Bedrock rule name means, among the rules holding a flag.
    private static net.minecraft.world.level.GameRules.Key<net.minecraft.world.level.GameRules.BooleanValue>
        flagRule(String bedrock) {
        return switch (bedrock) {
            case "commandBlockOutput" -> net.minecraft.world.level.GameRules.RULE_COMMANDBLOCKOUTPUT;
            case "doDayLightCycle" -> net.minecraft.world.level.GameRules.RULE_DAYLIGHT;
            case "doEntityDrops" -> net.minecraft.world.level.GameRules.RULE_DOENTITYDROPS;
            case "doFireTick" -> net.minecraft.world.level.GameRules.RULE_DOFIRETICK;
            case "doImmediateRespawn" -> net.minecraft.world.level.GameRules.RULE_DO_IMMEDIATE_RESPAWN;
            case "doInsomnia" -> net.minecraft.world.level.GameRules.RULE_DOINSOMNIA;
            case "doLimitedCrafting" -> net.minecraft.world.level.GameRules.RULE_LIMITED_CRAFTING;
            case "doMobLoot" -> net.minecraft.world.level.GameRules.RULE_DOMOBLOOT;
            case "doMobSpawning" -> net.minecraft.world.level.GameRules.RULE_DOMOBSPAWNING;
            case "doTileDrops" -> net.minecraft.world.level.GameRules.RULE_DOBLOCKDROPS;
            case "doWeatherCycle" -> net.minecraft.world.level.GameRules.RULE_WEATHER_CYCLE;
            case "drowningDamage" -> net.minecraft.world.level.GameRules.RULE_DROWNING_DAMAGE;
            case "fallDamage" -> net.minecraft.world.level.GameRules.RULE_FALL_DAMAGE;
            case "fireDamage" -> net.minecraft.world.level.GameRules.RULE_FIRE_DAMAGE;
            case "freezeDamage" -> net.minecraft.world.level.GameRules.RULE_FREEZE_DAMAGE;
            case "keepInventory" -> net.minecraft.world.level.GameRules.RULE_KEEPINVENTORY;
            case "mobGriefing" -> net.minecraft.world.level.GameRules.RULE_MOBGRIEFING;
            case "naturalRegeneration" -> net.minecraft.world.level.GameRules.RULE_NATURAL_REGENERATION;
            case "sendCommandFeedback" -> net.minecraft.world.level.GameRules.RULE_SENDCOMMANDFEEDBACK;
            case "showDeathMessages" -> net.minecraft.world.level.GameRules.RULE_SHOWDEATHMESSAGES;
            case "tntExplosionDropDecay" -> net.minecraft.world.level.GameRules.RULE_TNT_EXPLOSION_DROP_DECAY;
            default -> null;
        };
    }

    // The Java rule a Bedrock rule name means, among the rules holding a count.
    private static net.minecraft.world.level.GameRules.Key<net.minecraft.world.level.GameRules.IntegerValue>
        countRule(String bedrock) {
        return switch (bedrock) {
            case "maxCommandChainLength" -> net.minecraft.world.level.GameRules.RULE_MAX_COMMAND_CHAIN_LENGTH;
            case "playersSleepingPercentage" -> net.minecraft.world.level.GameRules.RULE_PLAYERS_SLEEPING_PERCENTAGE;
            case "randomTickSpeed" -> net.minecraft.world.level.GameRules.RULE_RANDOMTICKING;
            case "spawnRadius" -> net.minecraft.world.level.GameRules.RULE_SPAWN_RADIUS;
            default -> null;
        };
    }

    // A count a pack wrote, or null when the text does not read as one.
    private static Integer whole(String value) {
        try {
            return Integer.valueOf(value.trim());
        } catch (NumberFormatException unreadable) {
            return null;
        }
    }
    *///?}

    /**
     * Whether mobs are allowed to change the world around them.
     *
     * A Bedrock behaviour that takes or places a block says whether it obeys this rule, so a goal
     * doing either has to ask. 26 moved the rules into their own package and typed them by value.
     */
    public static boolean mobGriefing(ServerLevel level) {
        //? if >=26 {
        return level.getGameRules().get(GameRules.MOB_GRIEFING);
        //?} else {
        /*return level.getGameRules().getBoolean(net.minecraft.world.level.GameRules.RULE_MOBGRIEFING);
        *///?}
    }
}
