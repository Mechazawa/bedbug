package at.ioexception.mcaddon.clientgametest;

import at.ioexception.mcaddon.pack.McAddonPaths;
import at.ioexception.mcaddon.registry.ActiveAddons;
import at.ioexception.mcaddon.resource.AddonSet;
import at.ioexception.mcaddon.state.WorldAddonList;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.fabricmc.fabric.api.client.gametest.v1.world.TestWorldSave;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;

import java.nio.file.Path;
import java.util.Set;
import java.util.stream.IntStream;

/**
 * The Vibrant Visuals Tour gives its guide book to a player who has none, in a world Create World
 * made with the tour switched On and in a world made earlier whose list then turns the tour on. A
 * player with no room is given the book at their feet, once while it lies there.
 */
public final class TourGuideClientGameTest implements FabricClientGameTest {
    private static final String TOUR = "vvtour";
    private static final String GUIDE = "vvtour:guide";
    private static final int PATIENCE = 200;

    @Override
    public void runTest(ClientGameTestContext context) {
        Served.waitForInstalled(context);
        AddonSet before = ActiveAddons.installed();
        Path record = FabricLoader.getInstance().getConfigDir().resolve("mcaddon-bundled.json");
        Set<Path> earlier = BundledAddonsClientGameTest.entries(McAddonPaths.addons());
        try {
            TestWorldSave save;
            try (TestSingleplayerContext world = context.worldBuilder().create()) {
                save = world.getWorldSave();
                Worlds.waitForChunks(world);
            }
            Served.waitForInstalled(context);
            BundledAddonsClientGameTest.install(context);

            BundledAddonsClientGameTest.createWith(context, TOUR, world -> {
                waitForGuide(context, world);
                fullInventory(context, world);
            });
            Served.waitForInstalled(context);

            Path root = save.getSaveDirectory();
            WorldAddonList list = WorldAddonList.read(root).orElseThrow();
            list.naming(ActiveAddons.installed()).with(AddonRows.uuid(TOUR), true).write(root);
            try (TestSingleplayerContext world = save.open()) {
                Worlds.waitForChunks(world);
                Assert.that(ActiveAddons.isActive(TOUR), "The world does not play the tour.");
                waitForGuide(context, world);
            }
            Served.waitForInstalled(context);
        } finally {
            BundledAddonsClientGameTest.restore(context, before, earlier, record);
        }
    }

    /**
     * Stands the player on the stage, takes the book away and fills every slot of the inventory, then
     * counts the books at the feet. The stage keeps the book where it was dropped: on the generated
     * land of a new world it can fall or float out of the tour's reach, and the tour then rightly
     * gives another.
     */
    private static void fullInventory(ClientGameTestContext context, TestSingleplayerContext world) {
        Stage.build(context, world, "survival");
        world.getServer().runOnServer(server -> {
            ServerPlayer player = server.getPlayerList().getPlayers().get(0);
            IntStream.range(0, Inventory.INVENTORY_SIZE)
                .forEach(slot -> player.getInventory().setItem(slot, new ItemStack(Items.STONE, 64)));
        });
        Worlds.waitForServer(context, world.getServer(), server -> dropped(server) == 1, PATIENCE,
            server -> "A player with a full inventory was given " + dropped(server) + " guide books at the feet.");
        context.waitTicks(PATIENCE + 20);
        long dropped = world.getServer().computeOnServer(TourGuideClientGameTest::dropped);
        Assert.that(dropped == 1, "A player with a full inventory has " + dropped
            + " guide books at the feet, where the tour leaves one.");
        Assert.that(!world.getServer().computeOnServer(TourGuideClientGameTest::holdsGuide),
            "A player with a full inventory holds a guide book.");
    }

    /** The books within 8 blocks of the player's feet, which is how far the tour looks for one. */
    private static long dropped(MinecraftServer server) {
        ServerPlayer player = server.getPlayerList().getPlayers().get(0);
        return player.level().getEntitiesOfClass(ItemEntity.class, player.getBoundingBox().inflate(8)).stream()
            .filter(item -> BuiltInRegistries.ITEM.getKey(item.getItem().getItem()).toString().equals(GUIDE))
            .filter(item -> item.position().distanceTo(player.position()) <= 8)
            .count();
    }

    static void waitForGuide(ClientGameTestContext context, TestSingleplayerContext world) {
        Worlds.waitForServer(context, world.getServer(), TourGuideClientGameTest::holdsGuide, PATIENCE,
            server -> "The player was given no guide book. The inventory holds " + inventory(server));
    }

    private static boolean holdsGuide(MinecraftServer server) {
        ServerPlayer player = server.getPlayerList().getPlayers().get(0);
        return IntStream.range(0, player.getInventory().getContainerSize())
            .mapToObj(player.getInventory()::getItem)
            .anyMatch(stack -> BuiltInRegistries.ITEM.getKey(stack.getItem()).toString().equals(GUIDE));
    }

    private static String inventory(MinecraftServer server) {
        ServerPlayer player = server.getPlayerList().getPlayers().get(0);
        return IntStream.range(0, player.getInventory().getContainerSize())
            .mapToObj(player.getInventory()::getItem)
            .filter(stack -> !stack.isEmpty())
            .map(stack -> BuiltInRegistries.ITEM.getKey(stack.getItem()).toString())
            .toList().toString();
    }
}
