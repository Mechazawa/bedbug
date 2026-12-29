package at.ioexception.mcaddon.clientgametest;

import at.ioexception.mcaddon.client.render.VibrantVisuals;
import at.ioexception.mcaddon.platform.PlatformRender;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.minecraft.world.phys.Vec3;
import org.joml.Vector3f;

/**
 * Bedbug Vibrant draws a material instance's `alpha_masked_tint` as Bedrock's tint mask,
 * `mix(t, t x tint, t.a)` at an alpha of one (FINDINGS-RE 53.3 and 95.4).
 *
 * `tp:sod` is light grey with a grass tint its texture's alpha masks: the texture's left columns are
 * clear, its middle ones at half alpha and its right ones opaque. On its top face in plains the clear
 * part keeps the grey, neither dropped nor tinted, the opaque part takes plains' grass colour,
 * `#91bd59`, and the middle part half of it, where Java's cutout alone would tint it whole. All three
 * lie on one face in one light, so each over the clear part is its share of the grass colour as the
 * pack decodes an albedo, by the 2.2 power. `tp:bare`, a grey of 120 under the same light, is what the
 * clear part is weighed against.
 */
public final class AlphaMaskedTintClientGameTest implements FabricClientGameTest {
    private static final int[] PLAINS_GRASS = {0x91, 0xBD, 0x59};
    /** How far a part over the clear part may stray from its share of the grass colour, as a share. */
    private static final double TOLERANCE = 0.12;
    /** tp:sod's grey of 200 over tp:bare's 120, decoded as the pack decodes an albedo. */
    private static final double GREYS = Math.pow(200 / 120.0, 2.2);

    @Override
    public void runTest(ClientGameTestContext context) {
        if (!VibrantShaders.available()) return;
        try (TestSingleplayerContext world = context.worldBuilder().create();
             VibrantShaders _ = VibrantShaders.choose(context)) {
            Worlds.waitForChunks(world);
            Stage.build(context, world, "creative");
            world.getServer().runCommand("gamerule advance_time false");
            world.getServer().runCommand("fillbiome -12 108 -12 19 136 19 minecraft:plains");
            world.getServer().runCommand("setblock 0 " + (Stage.FLOOR + 1) + " 2 tp:sod");
            world.getServer().runCommand("setblock 2 " + (Stage.FLOOR + 1) + " 2 tp:bare");
            context.runOnClient(client -> PlatformRender.hideHud(client, true));
            Worlds.waitForChunks(world);

            context.runOnClient(client -> VibrantParts.set(VibrantVisuals.PBR, true));
            Vector3f clear = BlockPbrClientGameTest.ungraded(context, new Vec3(0.15, Stage.FLOOR + 2, 2.5));
            Vector3f half = BlockPbrClientGameTest.ungraded(context, new Vec3(0.5, Stage.FLOOR + 2, 2.5));
            Vector3f opaque = BlockPbrClientGameTest.ungraded(context, new Vec3(0.85, Stage.FLOOR + 2, 2.5));
            Vector3f bare = BlockPbrClientGameTest.ungraded(context, new Vec3(2.5, Stage.FLOOR + 2, 2.5));
            context.runOnClient(client -> {
                VibrantParts.set(VibrantVisuals.PBR, false);
                PlatformRender.hideHud(client, false);
            });
            world.getServer().runCommand("gamerule advance_time true");

            for (int channel = 0; channel < 3; channel++) {
                Assert.near(clear.get(channel) / bare.get(channel) / GREYS, 1, TOLERANCE, "channel " + channel
                    + " of tp:sod's clear part over tp:bare's top (" + clear + " over " + bare + "), over their two"
                    + " greys decoded, which a dropped or tinted texel misses");
            }
            // The sky's specular light adds the same light over any albedo, which shows in the dim blue
            // of the grass colour, so red and green are weighed and blue only held well under green.
            for (int channel = 0; channel < 2; channel++) {
                double grass = PLAINS_GRASS[channel] / 255.0;
                Assert.near(opaque.get(channel) / clear.get(channel) / Math.pow(grass, 2.2), 1, TOLERANCE, "channel "
                    + channel + " of tp:sod's opaque part over its clear part (" + opaque + " over " + clear
                    + "), over plains' grass colour decoded");
                double halfway = 1 + (grass - 1) * 128 / 255.0;
                Assert.near(half.get(channel) / clear.get(channel) / Math.pow(halfway, 2.2), 1, TOLERANCE, "channel "
                    + channel + " of tp:sod's part at half alpha over its clear part (" + half + " over " + clear
                    + "), over half of plains' grass colour decoded");
            }
            double blue = opaque.z / clear.z;
            double green = opaque.y / clear.y;
            Assert.that(blue < green * 0.4, () -> "tp:sod's opaque part keeps " + blue + " of its clear part's blue"
                + " against " + green + " of its green, though plains' grass colour holds a fifth of the blue"
                + " it holds of green.");
        }
    }
}
