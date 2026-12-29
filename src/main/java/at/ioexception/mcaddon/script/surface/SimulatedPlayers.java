package at.ioexception.mcaddon.script.surface;

import at.ioexception.mcaddon.platform.PlatformMobs;
import at.ioexception.mcaddon.script.ScriptCoverage;
import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.mojang.authlib.GameProfile;
import io.netty.channel.embedded.EmbeddedChannel;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.Connection;
import net.minecraft.network.chat.ChatType;
import net.minecraft.network.chat.PlayerChatMessage;
import net.minecraft.network.protocol.PacketFlow;
import net.minecraft.network.protocol.game.ServerboundPlayerActionPacket;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ClientInformation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.CommonListenerCookie;
import net.minecraft.util.Mth;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityDimensions;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.PathfinderMob;
import net.minecraft.world.entity.Pose;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.monster.zombie.Zombie;
import net.minecraft.world.entity.projectile.ProjectileUtil;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.pathfinder.Path;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.EntityHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import org.graalvm.polyglot.HostAccess;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.Supplier;

/**
 * The players a pack's game test spawns, each a server player joined over a connection whose far end
 * is a queue, driven every tick by what the test asked of it.
 *
 * A server player moves only when its client tells the server where it went, so each one is moved
 * here instead: the inputs a client would send are set on the player and `doTick` runs the player's
 * own movement over them, the way a connection's tick does for a real player.
 */
public final class SimulatedPlayers extends Surface {
    /** Bedrock's reach for `interact`. */
    private static final double INTERACT_REACH = 6;
    /** How close a straight walk has to come to its target to count as there. */
    private static final double ARRIVED = 0.25;
    /** How near `navigateToEntity` comes to the entity, which Bedrock gives as one block. */
    private static final double FOLLOW_RADIUS = 1;
    private static final String NOT_NAVIGATING = "{\"full\":false,\"path\":[]}";

    private final Map<UUID, Simulated> players = new HashMap<>();

    public SimulatedPlayers(MinecraftServer server, ScriptCoverage coverage) {
        super(server, coverage);
    }

    @HostAccess.Export
    public String spawn(String dimension, double x, double y, double z, String name, String gameMode) {
        ServerLevel level = level(dimension);
        if (level == null) return null;

        GameProfile profile = new GameProfile(UUID.randomUUID(), name);
        ServerPlayer player = new ServerPlayer(server, level, profile, ClientInformation.createDefault());
        Connection connection = new Connection(PacketFlow.SERVERBOUND);
        EmbeddedChannel channel = new EmbeddedChannel(connection);
        server.getPlayerList().placeNewPlayer(connection, player, CommonListenerCookie.createInitial(profile, false));
        PlatformMobs.placeAt(player, x, y, z, 0f, 0f);
        player.setGameMode(GameType.byName(gameMode.toLowerCase(java.util.Locale.ROOT), GameType.SURVIVAL));
        players.put(player.getUUID(), new Simulated(player, channel));
        return player.getStringUUID();
    }

    @HostAccess.Export
    public void remove(String id) {
        Simulated simulated = simulated(id);
        if (simulated == null) return;

        players.remove(simulated.player.getUUID());
        server.getPlayerList().remove(simulated.player);
        simulated.channel.close();
    }

    /** Moves every simulated player on by one tick. Called once per server tick. */
    public void tick() {
        players.values().forEach(Simulated::tick);
    }

    /** Takes every simulated player off the server, which is what a stopping script host does. */
    public void removeAll() {
        players.keySet().stream().map(UUID::toString).toList().forEach(this::remove);
    }

    @HostAccess.Export
    public double[] headRotation(String id) {
        Simulated simulated = simulated(id);
        return simulated == null ? new double[] {0, 0}
            : new double[] {simulated.player.getXRot(), simulated.player.getYHeadRot()};
    }

    @HostAccess.Export
    public void setSprinting(String id, boolean sprinting) {
        Simulated simulated = simulated(id);
        if (simulated != null) simulated.sprinting = sprinting;
    }

    @HostAccess.Export
    public boolean attack(String id) {
        Simulated simulated = simulated(id);
        if (simulated == null) return false;

        double reach = simulated.player.entityInteractionRange();
        return simulated.aimedAt(reach) instanceof EntityHitResult hit && simulated.attack(hit.getEntity());
    }

    @HostAccess.Export
    public boolean attackEntity(String id, String targetId) {
        Simulated simulated = simulated(id);
        Entity target = entity(targetId);
        return simulated != null && target != null && simulated.attack(target);
    }

    @HostAccess.Export
    public boolean breakBlock(String id, int x, int y, int z, int direction) {
        Simulated simulated = simulated(id);
        if (simulated == null) return false;

        BlockPos at = new BlockPos(x, y, z);
        BlockState state = simulated.player.level().getBlockState(at);
        if (!state.isSolidRender()) return false;
        simulated.startBreaking(at, Direction.from3DDataValue(direction));
        return true;
    }

    @HostAccess.Export
    public void stopBreaking(String id) {
        Simulated simulated = simulated(id);
        if (simulated != null) simulated.stopBreaking();
    }

    @HostAccess.Export
    public void chat(String id, String message) {
        Simulated simulated = simulated(id);
        if (simulated == null) return;

        server.getPlayerList().broadcastChatMessage(PlayerChatMessage.system(message), simulated.player,
            ChatType.bind(ChatType.CHAT, simulated.player));
    }

    @HostAccess.Export
    public boolean dropSelected(String id) {
        Simulated simulated = simulated(id);
        if (simulated == null || simulated.player.getMainHandItem().isEmpty()) return false;

        simulated.player.drop(false);
        return true;
    }

    @HostAccess.Export
    public void setFlying(String id, boolean flying) {
        Simulated simulated = simulated(id);
        if (simulated == null) return;

        simulated.player.getAbilities().flying = flying;
        simulated.player.onUpdateAbilities();
    }

    @HostAccess.Export
    public boolean glide(String id) {
        Simulated simulated = simulated(id);
        return simulated != null && !simulated.player.isFallFlying() && simulated.player.tryToStartFallFlying();
    }

    @HostAccess.Export
    public void stopGliding(String id) {
        Simulated simulated = simulated(id);
        if (simulated != null) simulated.player.stopFallFlying();
    }

    @HostAccess.Export
    public void setSwimming(String id, boolean swimming) {
        Simulated simulated = simulated(id);
        if (simulated != null) simulated.swimming = swimming;
    }

    @HostAccess.Export
    public boolean jump(String id) {
        Simulated simulated = simulated(id);
        if (simulated == null || !simulated.player.onGround()) return false;

        simulated.jumping = true;
        return true;
    }

    @HostAccess.Export
    public boolean interact(String id) {
        Simulated simulated = simulated(id);
        if (simulated == null) return false;

        return switch (simulated.aimedAt(INTERACT_REACH)) {
            case EntityHitResult hit -> simulated.interactWith(hit.getEntity());
            case BlockHitResult hit when hit.getType() == HitResult.Type.BLOCK -> simulated.useOn(
                simulated.player.getMainHandItem(), hit);
            default -> false;
        };
    }

    @HostAccess.Export
    public boolean interactWithBlock(String id, int x, int y, int z, int direction) {
        Simulated simulated = simulated(id);
        if (simulated == null) return false;

        BlockHitResult hit = hitOn(new BlockPos(x, y, z), Direction.from3DDataValue(direction), null);
        return simulated.useOn(simulated.player.getMainHandItem(), hit);
    }

    @HostAccess.Export
    public boolean interactWithEntity(String id, String targetId) {
        Simulated simulated = simulated(id);
        Entity target = entity(targetId);
        return simulated != null && target != null && simulated.interactWith(target);
    }

    /** `useItem` holds a copy of the stack for the use and puts the hand back, so nothing is spent. */
    @HostAccess.Export
    public boolean useItem(String id, String itemJson) {
        Simulated simulated = simulated(id);
        if (simulated == null) return false;

        return simulated.holding(Containers.stack(itemJson, ItemStack.EMPTY), stack -> simulated.use(stack));
    }

    @HostAccess.Export
    public boolean useItemInSlot(String id, int slot) {
        Simulated simulated = simulated(id);
        if (simulated == null) return false;

        simulated.player.getInventory().setSelectedSlot(slot);
        return simulated.use(simulated.player.getMainHandItem());
    }

    @HostAccess.Export
    public boolean useItemOnBlock(String id, String itemJson, int x, int y, int z, int direction,
        double[] face) {
        Simulated simulated = simulated(id);
        if (simulated == null) return false;

        BlockHitResult hit = hitOn(new BlockPos(x, y, z), Direction.from3DDataValue(direction), face);
        return simulated.holding(Containers.stack(itemJson, ItemStack.EMPTY), stack -> simulated.useOn(stack, hit));
    }

    @HostAccess.Export
    public boolean useItemInSlotOnBlock(String id, int slot, int x, int y, int z, int direction, double[] face) {
        Simulated simulated = simulated(id);
        if (simulated == null) return false;

        simulated.player.getInventory().setSelectedSlot(slot);
        BlockHitResult hit = hitOn(new BlockPos(x, y, z), Direction.from3DDataValue(direction), face);
        return simulated.useOn(simulated.player.getMainHandItem(), hit);
    }

    @HostAccess.Export
    public void stopUsingItem(String id) {
        Simulated simulated = simulated(id);
        if (simulated != null) simulated.player.releaseUsingItem();
    }

    @HostAccess.Export
    public void selectSlot(String id, int slot) {
        Simulated simulated = simulated(id);
        if (simulated != null) simulated.player.getInventory().setSelectedSlot(slot);
    }

    /** Walks along a direction in the world, a fraction of a walking pace per unit of speed. */
    @HostAccess.Export
    public void walk(String id, double east, double south, double speed) {
        Simulated simulated = simulated(id);
        if (simulated == null) return;

        Vec3 heading = new Vec3(east, 0, south);
        simulated.walkTowards(() -> simulated.player.position().add(heading.scale(1000)), speed, false, false);
    }

    /** Walks along a direction turned with the player, which `moveRelative` names. */
    @HostAccess.Export
    public void walkRelative(String id, double left, double forward, double speed) {
        Simulated simulated = simulated(id);
        if (simulated == null) return;

        simulated.relative = new Vec3(left, 0, forward);
        simulated.walkTowards(null, speed, false, false);
    }

    @HostAccess.Export
    public void walkTo(String id, double x, double y, double z, double speed, boolean faceTarget) {
        Simulated simulated = simulated(id);
        if (simulated == null) return;

        Vec3 target = new Vec3(x, y, z);
        simulated.walkTowards(() -> target, speed, faceTarget, true);
    }

    @HostAccess.Export
    public void stopMoving(String id) {
        Simulated simulated = simulated(id);
        if (simulated != null) simulated.stopWalking();
    }

    /**
     * Walks along a path Java's ground path finder plans to a spot, and answers what was planned as
     * JSON: whether the path reaches the spot, and its nodes as block positions.
     */
    @HostAccess.Export
    public String navigateTo(String id, double x, double y, double z, double speed) {
        Simulated simulated = simulated(id);
        if (simulated == null) return NOT_NAVIGATING;

        Vec3 target = new Vec3(x, y, z);
        return simulated.navigate(List.of(() -> target), 0, speed);
    }

    /** Follows an entity along planned paths to within a block of it, until told otherwise. */
    @HostAccess.Export
    public String navigateToEntity(String id, String targetId, double speed) {
        Simulated simulated = simulated(id);
        Entity target = entity(targetId);
        if (simulated == null || target == null) return NOT_NAVIGATING;

        return simulated.navigate(List.of(target::position), FOLLOW_RADIUS, speed);
    }

    /** Walks to each spot of a route in turn, each leg along its own planned path. */
    @HostAccess.Export
    public void navigateRoute(String id, double[] spots, double speed) {
        Simulated simulated = simulated(id);
        if (simulated == null || spots.length < 3) return;

        List<Supplier<Vec3>> route = new ArrayList<>();
        for (int i = 0; i + 2 < spots.length; i += 3) {
            Vec3 spot = new Vec3(spots[i], spots[i + 1], spots[i + 2]);
            route.add(() -> spot);
        }
        simulated.navigate(route, 0, speed);
    }

    @HostAccess.Export
    public void lookAt(String id, double x, double y, double z, String duration) {
        Simulated simulated = simulated(id);
        if (simulated == null) return;

        Vec3 target = new Vec3(x, y, z);
        simulated.look(() -> target, duration);
    }

    @HostAccess.Export
    public void lookAtEntity(String id, String targetId, String duration) {
        Simulated simulated = simulated(id);
        Entity target = entity(targetId);
        if (simulated == null || target == null) return;

        simulated.look(target::getEyePosition, duration);
    }

    @HostAccess.Export
    public void turnBody(String id, double degrees, boolean relative) {
        Simulated simulated = simulated(id);
        if (simulated == null) return;

        float yaw = (float) (relative ? simulated.player.getYRot() + degrees : degrees);
        simulated.player.setYRot(yaw);
        simulated.player.setYBodyRot(yaw);
        simulated.player.setYHeadRot(yaw);
    }

    @HostAccess.Export
    public boolean respawn(String id) {
        Simulated simulated = simulated(id);
        if (simulated == null || simulated.player.isAlive()) return false;

        ServerPlayer reborn = server.getPlayerList().respawn(simulated.player, false, Entity.RemovalReason.KILLED);
        players.put(reborn.getUUID(), new Simulated(reborn, simulated.channel));
        return true;
    }

    private Simulated simulated(String id) {
        UUID uuid = id == null ? null : at.ioexception.mcaddon.script.ScriptBridge.uuid(id);
        return uuid == null ? null : players.get(uuid);
    }

    /** A hit on a block's face, at the point a pack names on that face or at the face's middle. */
    private static BlockHitResult hitOn(BlockPos at, Direction face, double[] point) {
        Vec3 where = point == null
            ? Vec3.atCenterOf(at).add(Vec3.atLowerCornerOf(face.getUnitVec3i()).scale(0.5))
            : Vec3.atLowerCornerOf(at).add(point[0], point[1], point[2]);
        return new BlockHitResult(where, face, at, false);
    }

    /** One simulated player and what it was last asked to do. */
    private static final class Simulated {
        private final ServerPlayer player;
        private final EmbeddedChannel channel;
        private boolean sprinting;
        private boolean swimming;
        private boolean jumping;
        private Supplier<Vec3> walkTarget;
        private Vec3 relative;
        private double speed;
        private boolean faceWalk;
        private boolean stopsOnArrival;
        private Supplier<Vec3> lookTarget;
        private String lookDuration;
        private BlockPos breaking;
        private Direction breakingFace;
        private int breakingTicks;
        private Navigation navigation;

        private Simulated(ServerPlayer player, EmbeddedChannel channel) {
            this.player = player;
            this.channel = channel;
        }

        private void tick() {
            channel.releaseOutbound();
            if (player.isRemoved()) return;

            if (lookTarget != null) {
                face(lookTarget.get());
                if (lookDuration.equals("Instant")) lookTarget = null;
            }
            if (navigation != null) navigation.steer();
            Vec3 heading = heading();
            player.xxa = (float) heading.x;
            player.zza = (float) heading.z;
            player.setJumping(jumping);
            jumping = false;
            player.setSprinting(sprinting || swimming && player.isInWater());
            player.doTick();
            tickBreaking();
        }

        /** The movement input a client would send for this tick: sideways and forwards. */
        private Vec3 heading() {
            if (relative != null) return relative.normalize().scale(speed);
            if (walkTarget == null) return Vec3.ZERO;

            Vec3 towards = walkTarget.get().subtract(player.position());
            Vec3 flat = new Vec3(towards.x, 0, towards.z);
            if (stopsOnArrival && flat.length() < ARRIVED) {
                stopWalking();
                return Vec3.ZERO;
            }
            if (flat.lengthSqr() < 1.0E-8) return Vec3.ZERO;
            if (faceWalk) player.setYRot((float) (Mth.atan2(flat.z, flat.x) * Mth.RAD_TO_DEG) - 90f);

            double yaw = player.getYRot() * Mth.DEG_TO_RAD;
            Vec3 unit = flat.normalize();
            double forward = unit.x * -Math.sin(yaw) + unit.z * Math.cos(yaw);
            double left = unit.x * Math.cos(yaw) + unit.z * Math.sin(yaw);
            return new Vec3(left, 0, forward).scale(speed);
        }

        private void walkTowards(Supplier<Vec3> target, double pace, boolean faceTarget, boolean stops) {
            if (target != null) relative = null;
            navigation = null;
            walkTarget = target;
            speed = pace;
            faceWalk = faceTarget;
            stopsOnArrival = stops;
            if ("UntilMove".equals(lookDuration)) lookTarget = null;
        }

        private void stopWalking() {
            walkTarget = null;
            relative = null;
            navigation = null;
        }

        /**
         * Starts a walk along planned paths through each spot of a route, and answers the first
         * leg's plan. A player off the ground plans nothing and stays where it is.
         */
        private String navigate(List<Supplier<Vec3>> route, double radius, double pace) {
            stopWalking();
            if (!player.onGround()) return NOT_NAVIGATING;

            navigation = new Navigation(new ArrayDeque<>(route), radius);
            speed = pace;
            faceWalk = true;
            stopsOnArrival = false;
            if ("UntilMove".equals(lookDuration)) lookTarget = null;
            walkTarget = navigation::waypoint;
            return navigation.planned();
        }

        /**
         * A walk along the path Java's ground path finder plans for a mob of the player's size.
         *
         * A spot is reached within a quarter of a block across, and a moving spot within the
         * follow radius, planned again once it has moved a block from where the path ends. A node
         * is passed within Java's own waypoint distance for the player's width, a node a block
         * up is jumped to, and a walk that stays stuck by Java's rule for a mob ends.
         */
        private final class Navigation {
            private static final int STUCK_CHECK_TICKS = 100;
            /** How far past the target's own distance the search may go round an obstacle. */
            private static final int DETOUR = 16;

            private final Deque<Supplier<Vec3>> route;
            private final double radius;
            private Path path;
            private BlockPos plannedFor;
            private Vec3 stuckCheckFrom;
            private int sinceStuckCheck;

            private Navigation(Deque<Supplier<Vec3>> route, double radius) {
                this.route = route;
                this.radius = radius;
                plan();
            }

            private void plan() {
                Vec3 goal = route.peekFirst().get();
                plannedFor = BlockPos.containing(goal);
                stuckCheckFrom = player.position();
                sinceStuckCheck = 0;

                //? if >=26.2 {
                EntityType<Zombie> type = net.minecraft.world.entity.EntityTypes.ZOMBIE;
                //?} else {
                /*EntityType<Zombie> type = EntityType.ZOMBIE;
                *///?}
                PathfinderMob walker = new PathfinderMob(type, player.level()) {
                    @Override
                    protected EntityDimensions getDefaultDimensions(Pose pose) {
                        return player.getDimensions(Pose.STANDING);
                    }
                };
                walker.refreshDimensions();
                walker.setPos(player.position());
                walker.setOnGround(true);
                double distance = Math.sqrt(player.blockPosition().distSqr(plannedFor));
                walker.getAttribute(Attributes.FOLLOW_RANGE).setBaseValue(distance + DETOUR);
                walker.getNavigation().updatePathfinderMaxVisitedNodes();
                path = walker.getNavigation().createPath(plannedFor, (int) radius);
            }

            /** The plan as the script hands it back. */
            private String planned() {
                JsonArray nodes = new JsonArray();
                for (int i = 0; path != null && i < path.getNodeCount(); i++) {
                    BlockPos node = path.getNodePos(i);
                    JsonArray position = new JsonArray();
                    position.add(node.getX());
                    position.add(node.getY());
                    position.add(node.getZ());
                    nodes.add(position);
                }
                JsonObject json = new JsonObject();
                json.addProperty("full", path != null && path.canReach());
                json.add("path", nodes);
                return json.toString();
            }

            /** Moves the walk on: passes the nodes reached, jumps, plans again or ends. */
            private void steer() {
                Vec3 goal = route.peekFirst().get();
                if (radius > 0 && BlockPos.containing(goal).distManhattan(plannedFor) > 1) plan();
                if (path == null) {
                    stopWalking();
                    return;
                }

                double width = player.getBbWidth();
                double reach = width > 0.75 ? width / 2 : 0.75 - width / 2;
                while (!path.isDone() && flat(path.getNextEntityPos(player)) < reach
                    && Math.abs(path.getNextEntityPos(player).y - player.getY()) < 1) {
                    path.advance();
                }

                if (path.isDone()) {
                    double left = radius > 0 ? player.position().distanceTo(goal) : flat(goal);
                    if (left <= Math.max(radius, ARRIVED)) {
                        if (radius > 0) return;
                        route.removeFirst();
                        if (route.isEmpty()) {
                            stopWalking();
                            return;
                        }
                        plan();
                        return;
                    }
                    if (!path.canReach()) {
                        stopWalking();
                        return;
                    }
                } else if (path.getNextNodePos().getY() > player.getY() + player.maxUpStep()
                    && flat(path.getNextEntityPos(player)) < 1 && player.onGround()) {
                    jumping = true;
                }

                if (++sinceStuckCheck >= STUCK_CHECK_TICKS) {
                    float pace = player.getSpeed() >= 1 ? player.getSpeed() : player.getSpeed() * player.getSpeed();
                    double threshold = pace * STUCK_CHECK_TICKS * 0.25;
                    if (player.position().distanceToSqr(stuckCheckFrom) < threshold * threshold) {
                        stopWalking();
                        return;
                    }
                    stuckCheckFrom = player.position();
                    sinceStuckCheck = 0;
                }
            }

            /** Where the player heads this tick: the next node, then the spot itself, or nowhere. */
            private Vec3 waypoint() {
                if (path == null) return player.position();
                if (!path.isDone()) return path.getNextEntityPos(player);

                Vec3 goal = route.peekFirst().get();
                return radius > 0 && player.position().distanceTo(goal) <= radius ? player.position() : goal;
            }

            private double flat(Vec3 to) {
                return new Vec3(to.x - player.getX(), 0, to.z - player.getZ()).length();
            }
        }

        private void look(Supplier<Vec3> target, String duration) {
            lookTarget = target;
            lookDuration = duration;
            face(target.get());
        }

        private void face(Vec3 target) {
            Vec3 towards = target.subtract(player.getEyePosition());
            float yaw = (float) (Mth.atan2(towards.z, towards.x) * Mth.RAD_TO_DEG) - 90f;
            float pitch = (float) -(Mth.atan2(towards.y, towards.horizontalDistance()) * Mth.RAD_TO_DEG);
            player.setYRot(yaw);
            player.setXRot(pitch);
            player.setYHeadRot(yaw);
            player.setYBodyRot(yaw);
        }

        private HitResult aimedAt(double reach) {
            Vec3 eye = player.getEyePosition();
            Vec3 end = eye.add(player.getViewVector(1f).scale(reach));
            BlockHitResult block = player.level().clip(
                new ClipContext(eye, end, ClipContext.Block.OUTLINE, ClipContext.Fluid.NONE, player));
            Vec3 stop = block.getType() == HitResult.Type.MISS ? end : block.getLocation();
            AABB swept = player.getBoundingBox().expandTowards(end.subtract(eye)).inflate(1);
            EntityHitResult entity = ProjectileUtil.getEntityHitResult(player, eye, stop, swept,
                candidate -> !candidate.isSpectator() && candidate.isPickable(), eye.distanceToSqr(stop));
            return entity != null ? entity : block;
        }

        private boolean attack(Entity target) {
            if (player.getAttackStrengthScale(0.5f) < 1f) return false;

            player.attack(target);
            PlatformMobs.swing(player, InteractionHand.MAIN_HAND, true);
            return true;
        }

        private boolean interactWith(Entity target) {
            return player.interactOn(target, InteractionHand.MAIN_HAND, target.position()).consumesAction();
        }

        private boolean use(ItemStack stack) {
            if (player.getCooldowns().isOnCooldown(stack)) return false;
            return player.gameMode.useItem(player, player.level(), stack, InteractionHand.MAIN_HAND).consumesAction();
        }

        private boolean useOn(ItemStack stack, BlockHitResult hit) {
            return player.gameMode.useItemOn(player, player.level(), stack, InteractionHand.MAIN_HAND, hit)
                .consumesAction();
        }

        private boolean holding(ItemStack stack, java.util.function.Predicate<ItemStack> action) {
            ItemStack held = player.getMainHandItem();
            player.setItemInHand(InteractionHand.MAIN_HAND, stack);
            try {
                return action.test(stack);
            } finally {
                player.setItemInHand(InteractionHand.MAIN_HAND, held);
            }
        }

        private void startBreaking(BlockPos at, Direction face) {
            breaking = at;
            breakingFace = face;
            breakingTicks = 0;
            player.gameMode.handleBlockBreakAction(at, ServerboundPlayerActionPacket.Action.START_DESTROY_BLOCK, face,
                player.level().getMaxY(), 0);
            if (player.level().getBlockState(at).isAir()) breaking = null;
        }

        /** Hits the block until it breaks, sending the finish a client sends once its count is full. */
        private void tickBreaking() {
            if (breaking == null) return;

            BlockState state = player.level().getBlockState(breaking);
            if (state.isAir()) {
                breaking = null;
                return;
            }
            breakingTicks++;
            if (state.getDestroyProgress(player, player.level(), breaking) * breakingTicks < 1f) return;
            player.gameMode.handleBlockBreakAction(breaking, ServerboundPlayerActionPacket.Action.STOP_DESTROY_BLOCK,
                breakingFace, player.level().getMaxY(), 0);
            breaking = null;
        }

        private void stopBreaking() {
            if (breaking == null) return;

            player.gameMode.handleBlockBreakAction(breaking, ServerboundPlayerActionPacket.Action.ABORT_DESTROY_BLOCK,
                breakingFace, player.level().getMaxY(), 0);
            breaking = null;
        }
    }
}
