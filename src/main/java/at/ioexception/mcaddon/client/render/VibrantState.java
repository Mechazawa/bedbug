package at.ioexception.mcaddon.client.render;

import at.ioexception.mcaddon.McAddon;
import at.ioexception.mcaddon.bedrock.StarsColour;
import at.ioexception.mcaddon.bedrock.pbr.BrdfTable;
import at.ioexception.mcaddon.bedrock.water.MoteDrift;
import com.mojang.blaze3d.platform.NativeImage;
import at.ioexception.mcaddon.platform.PlatformRender;
import net.minecraft.client.Minecraft;
import net.minecraft.resources.Identifier;
import net.minecraft.world.level.dimension.DimensionType;

import java.nio.FloatBuffer;
import java.util.List;

/**
 * What the active add-ons and the options hand {@link VibrantPack}'s programs, which never change:
 * {@link #STATE}, an image of one row whose texels each hold a float as its four bytes
 * ({@link StateSlot}), written again every client tick and read by the pack as an Iris custom
 * texture, and the other images the pack reads.
 */
public final class VibrantState {
    public static final Identifier STATE = McAddon.id("dynamic/vibrant_state");
    /** Bedrock's split sum table ({@link BrdfTable}), which the pack reads as `brdfTable`. */
    private static final Identifier BRDF_TABLE = McAddon.id("dynamic/brdf_table");
    /** The rows written whether or not a world is open. */
    private static final List<StateRows> ANYWHERE = List.of(VibrantOptions::writeState, CameraSkyLight::writeAmbient,
        VibrantPackFiles::writeState);
    /** The rows of an open world, in the order they are written. */
    private static final List<StateRows> IN_WORLD = List.of(PlayerFog::writeState, CameraSkyLight::writeLight,
        CloudGrid::writeState, EndSky::writeFlash, SkyScattering::writeSky, ProbeSky::writeState,
        ColourGrading::writeState, WaterMedia::writeState, CausticsTexture::writeState);

    /** The under-water motes, which drift once a game tick and stand still while the game is paused. */
    private static final MoteDrift MOTES = new MoteDrift(0x6D6F746573L);
    /** {@link StateSlot#FRAME_ENCODED} of the state the pack draws with now. */
    private static boolean framesEncoded;

    private VibrantState() {
    }

    static void tick(Minecraft client) {
        if (client.level != null && !client.isPaused()) MOTES.tick(client.level.getGameTime());
        FloatBuffer state = FloatBuffer.allocate(StateSlot.COUNT);
        StateRows.Tick tick = new StateRows.Tick(client, client.level,
            client.level == null ? null : PlatformRender.mainCamera(client));
        ANYWHERE.forEach(rows -> rows.write(state, tick));
        if (tick.level() != null) {
            IN_WORLD.forEach(rows -> rows.write(state, tick));
            if (VibrantPack.drawsBedrockLight() && tick.level().getRainLevel(1) > 0) {
                WeatherColumns.around(tick.level(), tick.camera().blockPosition());
            }
            StateSlot.MOTES.put(state, MOTES.slots(tick.partialTick()));
        }
        write(state);
    }

    /**
     * Moves what Bedrock works out once a drawn frame to this frame's share of the last tick in the
     * state image: the under-water motes' layers and the stars' colour.
     */
    public static void frame(Minecraft client) {
        NativeImage image = VibrantPack.irisLoaded() ? MadeImages.pixels(STATE) : null;
        if (image == null) return;
        float partialTick = client.getDeltaTracker().getGameTimeDeltaPartialTick(false);
        float[] motes = MOTES.slots(partialTick);
        for (int i = 0; i < motes.length; i++) {
            image.setPixelABGR(StateSlot.MOTES.index() + i, 0, Float.floatToRawIntBits(motes[i]));
        }
        if (client.level != null && client.level.dimensionType().skybox() == DimensionType.Skybox.OVERWORLD) {
            float stars = StarsColour.of(CameraSkyLight.sunAngle(), client.level.getRainLevel(partialTick));
            image.setPixelABGR(StateSlot.STARS_COLOUR.index(), 0, Float.floatToRawIntBits(stars));
        }
        MadeImages.upload(STATE);
    }

    /** Puts the under-water motes' layers back at their start, so a test reads the same field every run. */
    public static void restartMotes() {
        MOTES.restart();
    }

    /** Where the under-water motes' layers stand. */
    public static double[] motePlace(int layer) {
        return MOTES.place(layer);
    }

    /**
     * Whether the frame in the main target is the pack's, written through `encodeFrame`. The pack does
     * that while the colour grade exposes the frame (Colour Grading on, or
     * {@link VibrantPack#drawsBedrockLight}), because the exposure lifts a dark frame by as much as
     * seven stops, and eight bits of sRGB then show every step between two levels as a band. Bedrock
     * holds the frame in floating point until it is tone mapped. 26.1.2 has no sixteen bit texture to
     * read it back into, so there it is left as it was.
     */
    public static boolean encodesFrames() {
        return framesEncoded && VibrantPack.drawing();
    }

    /** Uploads the state, and makes sure every other image the pack names exists. */
    private static void write(FloatBuffer state) {
        NativeImage image = MadeImages.pixels(STATE);
        if (image == null) {
            image = new NativeImage(NativeImage.Format.RGBA, StateSlot.COUNT, 1, false);
            MadeImages.register(STATE, image);
        }
        for (int i = 0; i < StateSlot.COUNT; i++) image.setPixelABGR(i, 0, Float.floatToRawIntBits(state.get(i)));
        MadeImages.upload(STATE);
        framesEncoded = state.get(StateSlot.FRAME_ENCODED.index()) > 0.5;
        CausticsTexture.placeholder();
        WeatherColumns.image();
        if (MadeImages.pixels(BRDF_TABLE) == null) MadeImages.register(BRDF_TABLE, brdfTable());
        ProbeSky.placeholders();
        VibrantPackFiles.showPointLightColours();
    }

    private static NativeImage brdfTable() {
        byte[] texels = BrdfTable.texels();
        NativeImage image = new NativeImage(NativeImage.Format.RGBA, BrdfTable.SIZE, BrdfTable.SIZE, false);
        for (int row = 0; row < BrdfTable.SIZE; row++) {
            for (int column = 0; column < BrdfTable.SIZE; column++) {
                int at = (row * BrdfTable.SIZE + column) * 4;
                image.setPixelABGR(column, row, 0xFF000000 | (texels[at + 1] & 0xFF) << 8 | texels[at] & 0xFF);
            }
        }
        return image;
    }
}
