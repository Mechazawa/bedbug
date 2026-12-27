package at.ioexception.mcaddon.client.render;

import at.ioexception.mcaddon.McAddon;
import at.ioexception.mcaddon.bedrock.pbr.ColumnLight;
import com.mojang.blaze3d.platform.NativeImage;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.Identifier;
import net.minecraft.world.level.LightLayer;
import net.minecraft.world.level.levelgen.Heightmap;

/**
 * The columns round the camera that rain and snow fall on, which `gbuffers_weather` reads their block
 * light from: Bedrock's weather pass takes it at the top of a drop's column, as its occlusion map of
 * {@link #SIDE} blocks a side holds it (FINDINGS-RE sections 63.6 and 93.1).
 *
 * {@link #IMAGE} holds a texel a column, at the column's world position modulo {@link #SIDE}. Red and
 * green are the height of the first block above the highest that stops motion or holds a fluid, plus
 * {@link #HEIGHT_OFFSET}, and blue the block light there times 17.
 */
public final class WeatherColumns {
    public static final Identifier IMAGE = McAddon.id("dynamic/weather_columns");
    static final int SIDE = 64;
    private static final int HEIGHT_OFFSET = 2048;

    private WeatherColumns() {
    }

    /** The image, registered empty where it is not yet. */
    static NativeImage image() {
        NativeImage image = MadeImages.pixels(IMAGE);
        if (image == null) {
            image = new NativeImage(NativeImage.Format.RGBA, SIDE, SIDE, true);
            MadeImages.register(IMAGE, image);
        }
        return image;
    }

    /** Writes the columns within half the side of the camera. */
    static void around(ClientLevel level, BlockPos camera) {
        NativeImage image = image();
        BlockPos.MutableBlockPos top = new BlockPos.MutableBlockPos();
        for (int x = camera.getX() - SIDE / 2; x < camera.getX() + SIDE / 2; x++) {
            for (int z = camera.getZ() - SIDE / 2; z < camera.getZ() + SIDE / 2; z++) {
                int height = level.getHeight(Heightmap.Types.MOTION_BLOCKING, x, z);
                ColumnLight light = ColumnLight.of(level.getBrightness(LightLayer.BLOCK, top.set(x, height, z)));
                image.setPixelABGR(Math.floorMod(x, SIDE), Math.floorMod(z, SIDE), light.green() << 28
                    | light.red() << 24 | light.intensity() << 16 | light.blue() << 12 | height + HEIGHT_OFFSET);
            }
        }
        MadeImages.upload(IMAGE);
    }
}
