package at.ioexception.mcaddon.clientgametest;

import at.ioexception.mcaddon.bedrock.pbr.SurfaceLight;
import at.ioexception.mcaddon.client.render.CameraSkyLight;
import at.ioexception.mcaddon.clientgametest.mixin.LightmapExtractorAccessor;
import at.ioexception.mcaddon.platform.PlatformRender;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.minecraft.client.renderer.state.LightmapRenderState;
import org.joml.Vector3f;

/** What Java's own light is at the camera, which a test of a lit surface compares the frame against. */
final class JavaLight {
    private JavaLight() {
    }

    /**
     * The light map's texel, in linear light, at full sky light and no block light, worked out as
     * Java's `lightmap.fsh` works it out.
     */
    static Vector3f fullSky(ClientGameTestContext context) {
        return context.computeOnClient(client -> {
            LightmapRenderState state = new LightmapRenderState();
            var extractor = ((LightmapExtractorAccessor) client.gameRenderer).mcaddon$lightmapExtractor();
            extractor.tick();
            extractor.extract(state, 0f);
            Vector3f texel = new Vector3f(state.skyLightColor).mul(state.skyFactor).add(state.ambientColor)
                .sub(state.darknessEffectScale, state.darknessEffectScale, state.darknessEffectScale);
            texel.set(Math.clamp(texel.x, 0f, 1f), Math.clamp(texel.y, 0f, 1f), Math.clamp(texel.z, 0f, 1f));
            float inverted = 1 - Math.max(texel.x, Math.max(texel.y, texel.z));
            float scaled = 1 - inverted * inverted * inverted * inverted;
            Vector3f lifted = new Vector3f(texel).mul(scaled / Math.max(1e-6f, 1 - inverted));
            texel.lerp(lifted, state.brightness);
            return SurfaceLight.linear(texel);
        });
    }

    /**
     * The light at the camera under the open sky with no block light: Java's light map at full sky,
     * Java's sky and fog colours, which the ambient specular reflects, over the render distance, and
     * the whole-world lighting's ambient terms with the camera's eased sky light.
     */
    static SurfaceLight.Light around(ClientGameTestContext context) {
        Vector3f fullSky = fullSky(context);
        return context.computeOnClient(client -> {
            float partial = client.getDeltaTracker().getGameTimeDeltaPartialTick(false);
            return new SurfaceLight.Light(fullSky, fullSky, 1, new Vector3f(),
                PlatformRender.skyColour(PlatformRender.mainCamera(client), partial),
                PlatformRender.fogColour(PlatformRender.mainCamera(client), partial),
                client.options.getEffectiveRenderDistance() * 16f, CameraSkyLight.ambient());
        });
    }
}
