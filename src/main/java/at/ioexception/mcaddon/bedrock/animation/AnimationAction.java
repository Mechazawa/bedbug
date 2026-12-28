package at.ioexception.mcaddon.bedrock.animation;

import at.ioexception.mcaddon.bedrock.molang.MolangEnvironment;
import at.ioexception.mcaddon.bedrock.molang.MolangExpression;
import at.ioexception.mcaddon.bedrock.molang.MolangParser;
import at.ioexception.mcaddon.registry.AddonEntityType;
import at.ioexception.mcaddon.server.EntityEvents;
import at.ioexception.mcaddon.server.PackCommand;
import at.ioexception.mcaddon.server.ServerSession;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;

/**
 * One statement an animation's timeline or a controller state fires.
 *
 * Bedrock writes all three kinds as plain strings and tells them apart by how each begins: `@s name`
 * raises one of the entity's own events, a leading slash is a command run from the entity, and
 * anything else is Molang. The first two change the world, which a behaviour pack's clip is written
 * for and a resource pack's clip has no way to do, so each answers only where there is a server to
 * answer it.
 */
public sealed interface AnimationAction {
    /** Reads the kind out of the string, which is how Bedrock decides it too. */
    static AnimationAction of(String written) {
        String statement = written.trim();
        if (statement.startsWith("@s ")) return new Event(statement.substring(3).trim());
        if (statement.startsWith("/")) return new Command(statement.substring(1));
        return new Expression(MolangParser.parse(statement));
    }

    /**
     * Acts on the entity the clip is playing on.
     *
     * The entity is null where a clip is run with nothing standing in a world, which leaves the
     * Molang half of a timeline the only part with anywhere to land.
     */
    void run(Entity entity, MolangEnvironment environment);

    record Expression(MolangExpression statement) implements AnimationAction {
        @Override
        public void run(Entity entity, MolangEnvironment environment) {
            statement.evaluate(environment);
        }
    }

    /** One of the events the entity's own definition declares, raised on the entity itself. */
    record Event(String name) implements AnimationAction {
        @Override
        public void run(Entity entity, MolangEnvironment environment) {
            if (entity == null || !(entity.level() instanceof ServerLevel)) return;
            if (ServerSession.stateOf(entity) == null) return;
            EntityEvents.trigger(entity, name, null);
        }
    }

    /**
     * A command run as the entity, so `@s` is the entity and a relative position is its own.
     *
     * The authority behind it is the server's rather than the entity's. A mob carries none of its
     * own, and a behaviour pack writing a command means the one the console would run. The line is
     * in Bedrock's dialect, written by the add-on that declared the entity.
     */
    record Command(String line) implements AnimationAction {
        @Override
        public void run(Entity entity, MolangEnvironment environment) {
            if (entity == null || !(entity.level() instanceof ServerLevel level)) return;

            AddonEntityType kind = AddonEntityType.tryFrom(entity.getType());
            PackCommand command = PackCommand.tryFrom(kind == null ? null : kind.namespace(), line);
            if (command == null) return;

            CommandSourceStack source = level.getServer().createCommandSourceStack()
                .withLevel(level)
                .withEntity(entity)
                .withPosition(entity.position())
                .withRotation(entity.getRotationVector());
            command.run(source, AddonEntityType.gapsOf(entity.getType()));
        }
    }
}
