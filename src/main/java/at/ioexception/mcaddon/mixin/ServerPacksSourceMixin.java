package at.ioexception.mcaddon.mixin;

import at.ioexception.mcaddon.registry.ActiveAddons;
import at.ioexception.mcaddon.resource.AddonSet;
import at.ioexception.mcaddon.state.WorldAddonList;
import net.fabricmc.api.EnvType;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.server.packs.repository.ServerPacksSource;
import net.minecraft.world.level.storage.LevelResource;
import net.minecraft.world.level.storage.LevelStorageSource;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import java.util.Optional;

/**
 * Plays a world with the add-ons its list turns on, before the data packs are offered to it.
 *
 * Every world a dedicated server, a single player game or a world being created opens builds its
 * pack repository here first. A client opening a saved world has activated its set and reloaded
 * its resources before this runs.
 */
@Mixin(ServerPacksSource.class)
public abstract class ServerPacksSourceMixin {
    @Inject(method = "createPackRepository(Lnet/minecraft/world/level/storage/LevelStorageSource$LevelStorageAccess;)"
        + "Lnet/minecraft/server/packs/repository/PackRepository;", at = @At("HEAD"))
    private static void mcaddon$openWorld(LevelStorageSource.LevelStorageAccess access,
                                          CallbackInfoReturnable<?> info) {
        // A saved world with no list takes the defaults of the installed set; one being made without
        // a list chosen takes the defaults of the set its data packs were just loaded with.
        AddonSet fallback = access.hasWorldData() ? ActiveAddons.installed() : ActiveAddons.active();
        // A dedicated server writes the installed add-ons a saved list lacks into it as off, so its
        // operator can turn one on; a client asks the player about them before the world opens.
        AddonSet named = FabricLoader.getInstance().getEnvironmentType() == EnvType.SERVER
            ? ActiveAddons.installed() : AddonSet.EMPTY;
        ActiveAddons.open(WorldAddonList.open(access.getLevelPath(LevelResource.ROOT),
            () -> mcaddon$chosen(), fallback, named));
    }

    /** The list Create World picked for the world being made, which only a client holds. */
    @Unique
    private static Optional<WorldAddonList> mcaddon$chosen() {
        return FabricLoader.getInstance().getEnvironmentType() == EnvType.CLIENT
            ? at.ioexception.mcaddon.client.WorldAddons.takePending() : Optional.empty();
    }
}
