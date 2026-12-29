package at.ioexception.mcaddon.clientgametest;

import at.ioexception.mcaddon.bedrock.pbr.SurfaceLight;
import at.ioexception.mcaddon.client.render.ColourGrading;
import at.ioexception.mcaddon.client.render.VibrantVisuals;
import at.ioexception.mcaddon.platform.PlatformRender;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.minecraft.client.CloudStatus;
import net.minecraft.world.attribute.EnvironmentAttributes;
import net.minecraft.world.phys.Vec3;
import org.joml.Vector3f;

import java.util.stream.IntStream;

/**
 * The sun's highlight on a smooth metal keeps the metal's own hue, under Bedbug Vibrant with PBR and
 * Sun Shadows on.
 *
 * The player looks at the place on a floor of `tp:brass`, a yellow metal of albedo (230, 180, 60) and
 * roughness 0.3, that mirrors the sun late in the morning. There the light is far past one in red and
 * green and under it in blue, and the pack hands it on to the colour grade past the top `generic`
 * shows, so the grade shows red over green as the albedo has it. The brightest pixel of the middle
 * {@link #SEARCH} pixels has to show red at least {@link #LEAST_RED_OVER_GREEN} levels over green. Cut
 * at one in each channel before it was handed on, the light showed red and green equal, a flat pale
 * yellow, (223, 223, 170); handed on whole it shows (253, 225, 149).
 */
public final class MetalHighlightClientGameTest implements FabricClientGameTest {
    private static final int PATIENCE = 100;
    private static final int SEARCH = 120;
    private static final int LEAST_RED_OVER_GREEN = 10;

    @Override
    public void runTest(ClientGameTestContext context) {
        // The highlight keeps its hue only where light past one is handed on, which 26.1.2 stops at one.
        if (!VibrantShaders.available() || !VibrantShaders.SCENE_LIGHT_PAST_ONE) return;
        try (TestSingleplayerContext world = context.worldBuilder().create();
             VibrantShaders shaders = VibrantShaders.choose(context)) {
            Worlds.waitForChunks(world);
            Stage.build(context, world, "creative");
            world.getServer().runCommand("fillbiome -12 108 -12 19 136 19 minecraft:plains");
            world.getServer().runCommand("fill -8 " + Stage.FLOOR + " -8 8 " + Stage.FLOOR + " 8 tp:brass");
            world.getServer().runCommand("tick freeze");
            world.getServer().runCommand("time set 4000");
            CloudStatus clouds = context.computeOnClient(client -> client.options.cloudStatus().get());
            context.runOnClient(client -> {
                PlatformRender.hideHud(client, true);
                client.options.cloudStatus().set(CloudStatus.OFF);
                VibrantParts.set(VibrantVisuals.PBR, true);
                VibrantParts.set(VibrantVisuals.SUN_SHADOWS, true);
            });
            Worlds.waitForClient(context, client -> ColourGrading.current().toneMaps(), PATIENCE,
                () -> "the frame Bedbug Vibrant lights is not tone mapped.");
            context.waitTicks(10);

            Vec3 spot = context.computeOnClient(client -> {
                Vector3f sun = SurfaceLight.lightDirection(Worlds.camera(client).attributeProbe()
                    .getValue(EnvironmentAttributes.SUN_ANGLE, 0));
                Vec3 eye = client.player.getEyePosition();
                double along = (eye.y - (Stage.FLOOR + 1)) / sun.y;
                return eye.add(new Vec3(sun.x, -sun.y, sun.z).scale(along));
            });
            shaders.pixelAt(spot);
            int[] square = shaders.middle(SEARCH);
            int brightest = IntStream.of(square).boxed()
                .max((one, other) -> Double.compare(VibrantShaders.luminance(one), VibrantShaders.luminance(other)))
                .orElseThrow();

            context.runOnClient(client -> {
                VibrantParts.set(VibrantVisuals.PBR, false);
                VibrantParts.set(VibrantVisuals.SUN_SHADOWS, false);
                client.options.cloudStatus().set(clouds);
                PlatformRender.hideHud(client, false);
            });
            world.getServer().runCommand("tick unfreeze");
            Assert.that((brightest >> 16 & 0xFF) - (brightest >> 8 & 0xFF) >= LEAST_RED_OVER_GREEN,
                () -> "the sun's highlight on tp:brass is " + Integer.toHexString(brightest & 0xFFFFFF)
                    + ", its red and green cut to one alike.");
        }
    }
}
