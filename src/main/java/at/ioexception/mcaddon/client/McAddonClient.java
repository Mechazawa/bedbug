package at.ioexception.mcaddon.client;

import at.ioexception.mcaddon.bedrock.camera.CameraInstruction;
import at.ioexception.mcaddon.bedrock.camera.CameraShake;
import at.ioexception.mcaddon.bedrock.camera.CameraView;
import at.ioexception.mcaddon.bedrock.fog.FogDefinition;
import at.ioexception.mcaddon.client.render.AddonClientAssets;
import at.ioexception.mcaddon.client.render.AddonEntityRenderer;
import at.ioexception.mcaddon.client.render.AddonParticleProvider;
import at.ioexception.mcaddon.client.render.Animators;
import at.ioexception.mcaddon.client.render.JavaModelPoses;
import at.ioexception.mcaddon.client.render.EntityProperties;
import at.ioexception.mcaddon.client.render.PlayerFog;
import at.ioexception.mcaddon.client.screen.AddonFormScreen;
import at.ioexception.mcaddon.network.Channels;
import at.ioexception.mcaddon.platform.Platform;
import at.ioexception.mcaddon.registry.ActiveAddons;
import at.ioexception.mcaddon.registry.AddonEntities;
import at.ioexception.mcaddon.server.PlayerCameras;
import at.ioexception.mcaddon.server.PlayerFogs;
import at.ioexception.mcaddon.server.PlayerHuds;
import at.ioexception.mcaddon.server.PlayerInputs;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientEntityEvents;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayConnectionEvents;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.world.entity.EntityType;

import java.util.List;

public final class McAddonClient implements ClientModInitializer {
    @Override
    public void onInitializeClient() {
        at.ioexception.mcaddon.client.render.GradePass.register();
        at.ioexception.mcaddon.client.render.SkyPass.register();
        at.ioexception.mcaddon.client.render.FireOverlay.register();
        at.ioexception.mcaddon.client.render.CameraSkyLight.register();
        at.ioexception.mcaddon.client.render.WeatherWeights.register();
        at.ioexception.mcaddon.client.render.VibrantPack.register();
        at.ioexception.mcaddon.client.download.MojangDownload.register();
        at.ioexception.mcaddon.client.download.DownloadConsent.register();
        at.ioexception.mcaddon.bedrock.entity.EntityReference.readOnClientWith(Animators::scopeOf);
        follow(ActiveAddons.active());
        ActiveAddons.onActivate(McAddonClient::follow);
        at.ioexception.mcaddon.client.screen.PackUi.read(ActiveAddons.active());
        ActiveAddons.onActivate(at.ioexception.mcaddon.client.screen.PackUi::read);
        AddonSession.register();
        PlayerPackSettings.load();
        at.ioexception.mcaddon.client.screen.AddonsScreen.register();
        at.ioexception.mcaddon.pack.ReceivedArchives.inCache().prune();

        Channels.receiveProperties((entityId, json) -> {
            EntityProperties.accept(entityId, json);
            mirrorGroups(net.minecraft.client.Minecraft.getInstance().level == null
                ? null : net.minecraft.client.Minecraft.getInstance().level.getEntity(entityId));
        });
        Channels.receiveAnimation(Animators::play);
        Channels.receiveSeatTurn((mountId, riderId, turn) -> {
            net.minecraft.client.multiplayer.ClientLevel level = net.minecraft.client.Minecraft.getInstance().level;
            if (level != null && level.getEntity(mountId) instanceof at.ioexception.mcaddon.entity.AddonEntity mount) {
                mount.seats().accept(riderId, turn);
            }
        });
        Channels.receiveParticle((effect, x, y, z) ->
            at.ioexception.mcaddon.client.render.AddonEmitters.start(effect,
                new net.minecraft.world.phys.Vec3(x, y, z)));
        Channels.receiveForm(AddonFormScreen::receive);
        Channels.receiveInstructions((kind, body) -> {
            ClientSession session = ClientSession.current();
            if (!session.connected()) return;
            switch (kind) {
                case PlayerCameras.KIND -> session.camera.accept(CameraInstruction.decode(body));
                case PlayerCameras.SHAKE -> session.camera.shake(CameraShake.decode(body));
                case PlayerFogs.KIND -> PlayerFog.accept(FogDefinition.decode(body));
                case PlayerHuds.KIND -> session.hud.accept(Integer.parseInt(body));
                case PlayerInputs.KIND -> session.input.accept(Integer.parseInt(body));
                case at.ioexception.mcaddon.server.Music.KIND -> PlayerMusic.accept(body);
                case CameraView.FADE -> at.ioexception.mcaddon.client.render.PlayerFade.accept(body);
                case CameraView.FOV -> at.ioexception.mcaddon.client.render.PlayerFov.accept(body,
                    net.minecraft.client.Minecraft.getInstance().options.fov().get());
                case at.ioexception.mcaddon.server.PlayerControlSchemes.KIND -> session.control.accept(body);
                case at.ioexception.mcaddon.bedrock.aim.AimAssistTargeting.KIND -> PlayerAimAssist.accept(body);
                case at.ioexception.mcaddon.server.BedrockRules.KIND ->
                    at.ioexception.mcaddon.client.render.PlayerRules.accept(body);
                case at.ioexception.mcaddon.server.WebSockets.CONNECT, at.ioexception.mcaddon.server.WebSockets.ANSWER,
                    at.ioexception.mcaddon.server.WebSockets.EVENT -> WebSocketLink.accept(kind, body);
                case at.ioexception.mcaddon.server.ServerIdentity.KIND -> TrustedServers.presented(body);
                case at.ioexception.mcaddon.bedrock.entity.LevelSeed.KIND ->
                    at.ioexception.mcaddon.bedrock.entity.LevelSeed.accept(body);
                case at.ioexception.mcaddon.server.WorldPackSettings.KIND -> PlayerPackSettings.accept(body);
                case at.ioexception.mcaddon.report.Compatibility.KIND -> Platform.setScreen(
                    new at.ioexception.mcaddon.client.screen.AddonReportScreen(null,
                        at.ioexception.mcaddon.report.Compatibility.decode(body)));
                case at.ioexception.mcaddon.script.surface.Sounds.KIND -> PlayerSounds.accept(body);
                case at.ioexception.mcaddon.bedrock.shape.ShownText.KIND ->
                    at.ioexception.mcaddon.client.render.PlayerShapes.accept(body);
                default -> {
                }
            }
        });
        //? if >=26 {
        net.fabricmc.fabric.api.client.rendering.v1.level.LevelRenderEvents.COLLECT_SUBMITS.register(context ->
            at.ioexception.mcaddon.client.render.PlayerShapes.submit(context.submitNodeCollector(),
                context.poseStack()));
        //?}
        Platform.drawOverHud(at.ioexception.mcaddon.McAddon.id("paper_doll"),
            at.ioexception.mcaddon.client.render.PaperDoll::draw);
        Platform.drawOverHud(at.ioexception.mcaddon.McAddon.id("bedrock_rules"),
            at.ioexception.mcaddon.client.render.PlayerRules::draw);
        Platform.drawOverHud(at.ioexception.mcaddon.McAddon.id("aim_assist"), PlayerAimAssist::draw);
        Platform.drawOverHud(at.ioexception.mcaddon.McAddon.id("bedrock_screen"),
            at.ioexception.mcaddon.client.render.PlayerFade::draw);
        Platform.drawOverHud(at.ioexception.mcaddon.McAddon.id("control_pointer"),
            painter -> ClientSession.current().control.drawPointer(painter));
        Platform.drawOverHud(at.ioexception.mcaddon.McAddon.id("pack_hud"),
            at.ioexception.mcaddon.client.render.PackHudText::draw);
        // A chunk the server sends again is read into the chunk the client already holds.
        net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientChunkEvents.CHUNK_LOAD
            .register((level, chunk) -> {
                at.ioexception.mcaddon.block.BorderColumns.forget(chunk);
                at.ioexception.mcaddon.client.render.WaterBiomes.loaded(chunk);
                at.ioexception.mcaddon.client.render.WaterLight.loaded(chunk);
            });
        net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientChunkEvents.CHUNK_UNLOAD
            .register((level, chunk) -> at.ioexception.mcaddon.client.render.UnderwaterLight.unloaded(chunk));

        // Before the client's own tick, whose pick the target is laid over.
        net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents.START_CLIENT_TICK
            .register(PlayerAimAssist::tick);
        net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents.END_CLIENT_TICK
            .register(client -> {
                ClientSession.follow(ClientSession.current());
                at.ioexception.mcaddon.client.render.AddonEmitters.tick();
                at.ioexception.mcaddon.client.render.PaperDoll.tick(client);
                PlayerMusic.tick();
                PlayerSounds.tick();
                TrustedServers.tick(client);
                if (client.level != null) Animators.tickOffscreen(client.level);
            });
        if (FabricLoader.getInstance().isDevelopmentEnvironment()) {
            net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents.END_CLIENT_TICK
                .register(ScreenshotRequests::tick);
            net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents.END_CLIENT_TICK
                .register(LanRequests::tick);
        }

        ClientEntityEvents.ENTITY_LOAD.register((entity, level) -> mirrorGroups(entity));
        ClientEntityEvents.ENTITY_UNLOAD.register((entity, level) -> {
            Animators.forget(entity.getId());
            JavaModelPoses.forget(entity.getId());
            EntityProperties.forget(entity.getId());
        });
        // A connection the server ends is noticed on the network thread, and the task handed to the
        // render thread from there is dropped as the client takes the connection down, so a new
        // connection starts by forgetting the last one as well.
        ClientPlayConnectionEvents.DISCONNECT.register(
            (handler, client) -> client.execute(McAddonClient::forgetConnection));
        ClientPlayConnectionEvents.JOIN.register((handler, sender, client) -> {
            ClientSession.follow(ClientSession.of(handler));
            forgetConnection();
            WebSocketLink.joined();
        });
    }

    /** Everything a connection told this client, which the next connection tells it again. */
    private static void forgetConnection() {
        Animators.clear();
        JavaModelPoses.clear();
        EntityProperties.clear();
        PlayerFog.clear();
        PlayerAimAssist.clear();
        PlayerMusic.clear();
        PlayerSounds.clear();
        TrustedServers.clear();
        PlayerPackSettings.clear();
        at.ioexception.mcaddon.client.render.PlayerFade.clear();
        at.ioexception.mcaddon.client.render.PlayerFov.clear();
        at.ioexception.mcaddon.client.render.PlayerRules.clear();
        at.ioexception.mcaddon.client.render.PackHudText.clear();
        at.ioexception.mcaddon.client.render.PlayerShapes.clear();
        at.ioexception.mcaddon.client.render.AddonEmitters.clear();
    }

    /** What the drawing side registers once per object, so an object registered later is prepared too. */
    private static final java.util.Set<Object> PREPARED = new java.util.HashSet<>();
    private static final java.util.Set<net.minecraft.world.item.Item> TINTED = new java.util.HashSet<>();
    private static boolean started;

    /**
     * Prepares the drawing side for the active add-ons: their models, a renderer for every entity
     * type and a provider for every particle type registered so far, a tint for every dyeable item,
     * what the game prepared for every item at startup for an item registered since, Java's biome
     * colours for every block a material instance tints, and creative
     * tabs built again the next time they are opened.
     */
    private static void follow(at.ioexception.mcaddon.resource.AddonSet set) {
        AddonClientAssets.load(set);
        at.ioexception.mcaddon.client.render.VibrantSettings.follow(set);
        AddonEntities.all().keySet().stream().filter(PREPARED::add)
            .forEach(type -> Platform.registerEntityRenderer(cast(type), AddonEntityRenderer::new));
        at.ioexception.mcaddon.registry.AddonParticles.all().keySet().stream()
            .filter(identifier -> PREPARED.add(at.ioexception.mcaddon.registry.AddonParticles.typeOf(identifier)))
            .forEach(identifier -> Platform.registerParticle(
                at.ioexception.mcaddon.registry.AddonParticles.typeOf(identifier),
                sprites -> new AddonParticleProvider(identifier, sprites)));
        List<net.minecraft.world.item.Item> late = net.minecraft.core.registries.BuiltInRegistries.ITEM.stream()
            .filter(PREPARED::add).toList();
        // The game prepares every item there is as it starts, which is after the first of these.
        if (started) late.forEach(Platform::prepareLateItem);
        started = true;
        Platform.registerDyeTint(at.ioexception.mcaddon.registry.AddonItems.dyeable().stream()
            .filter(TINTED::add).toList());
        Platform.registerBlockTints(at.ioexception.mcaddon.registry.AddonBlocks.tinted().stream()
            .filter(PREPARED::add).toList());
        at.ioexception.mcaddon.mixin.CreativeModeTabsAccessor.mcaddon$setCachedParameters(null);
        at.ioexception.mcaddon.client.render.VibrantPack.follow();
    }

    /** Properties can arrive before the entity they belong to, so both arrivals apply them. */
    private static void mirrorGroups(net.minecraft.world.entity.Entity entity) {
        if (entity instanceof at.ioexception.mcaddon.entity.AddonEntity addon) {
            addon.mirrorGroups(EntityProperties.of(entity.getId()));
        }
    }

    /**
     * The registry holds the types without their entity class, which the renderer's signature needs.
     *
     * Every type in that map was built from `AddonEntity::new`, so the cast is safe and there is no
     * way to say so in the type system from here.
     */
    @SuppressWarnings("unchecked")
    private static <T extends net.minecraft.world.entity.Entity> EntityType<T> cast(EntityType<?> type) {
        return (EntityType<T>) type;
    }
}
