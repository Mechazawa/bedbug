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

    /** Takes the book away and fills every slot of the inventory, then counts the books at the feet. */
    private static void fullInventory(ClientGameTestContext context, TestSingleplayerContext world) {
        world.getServer().runOnServer(server -> {
            ServerPlayer player = server.getPlayerList().getPlayers().get(0);
            IntStream.range(0, Inventory.INVENTORY_SIZE)
                .forEach(slot -> player.getInventory().setItem(slot, new ItemStack(Items.STONE, 64)));
        });
        Worlds.waitForServer(context, world.getServer(), server -> dropped(server) == 1, PATIENCE,
            server -> "A player with a full inventory was given " + dropped(server) + " guide books at the feet.");
        context.waitTicks(PATIENCE + 20);
        Assert.that(world.getServer().computeOnServer(TourGuideClientGameTest::dropped) == 1,
            "The tour gave a second book while the first still lay at the player's feet.");
        Assert.that(!world.getServer().computeOnServer(TourGuideClientGameTest::holdsGuide),
            "A player with a full inventory holds a guide book.");
    }

    private static long dropped(MinecraftServer server) {
        ServerPlayer player = server.getPlayerList().getPlayers().get(0);
        return player.level().getEntitiesOfClass(ItemEntity.class, player.getBoundingBox().inflate(8)).stream()
            .filter(item -> BuiltInRegistries.ITEM.getKey(item.getItem().getItem()).toString().equals(GUIDE))
            .count();
    }

    private static void waitForGuide(ClientGameTestContext context, TestSingleplayerContext world) {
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
