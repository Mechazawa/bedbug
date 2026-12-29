package at.ioexception.mcaddon.client.render;

import at.ioexception.mcaddon.bedrock.shape.ShownText;
import at.ioexception.mcaddon.platform.PlatformRender;
import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.util.FormattedCharSequence;
import net.minecraft.world.phys.Vec3;
import org.joml.Quaternionf;
import org.joml.Vector3f;

import java.util.List;

/**
 * The text primitives the server says this player sees, drawn into the world each frame.
 *
 * A shape is drawn the way Java draws a name tag: lit at full brightness, a font pixel a fortieth
 * of a block at a scale of one, centred on its location, with a plate behind it. One that does not
 * use its own rotation faces the camera. One that does faces the way its pitch, yaw and roll turn
 * it, and from behind it is drawn turned half a circle, so it reads the right way round, unless the
 * pack hid that side.
 */
public final class PlayerShapes {
    private static final float FONT_PIXEL = 0.025f;
    private static final int FULL_BRIGHT = 0xF000F0;
    /** How far behind the text its plate sits, in font pixels, so the text is not drawn into it. */
    private static final float PLATE_DEPTH = -0.1f;
    private static final int UNWRAPPED = 100_000;

    private static List<ShownText> held = List.of();

    private PlayerShapes() {
    }

    public static void accept(String body) {
        held = ShownText.decode(body);
    }

    public static List<ShownText> held() {
        return held;
    }

    public static void clear() {
        held = List.of();
    }

    public static void submit(SubmitNodeCollector collector, PoseStack poseStack) {
        Minecraft client = Minecraft.getInstance();
        if (client.level == null || held.isEmpty()) return;

        Vec3 camera = PlatformRender.cameraPosition();
        float partialTick = client.getDeltaTracker().getGameTimeDeltaPartialTick(false);
        double clientReach = client.options.getEffectiveRenderDistance() * 16.0;
        for (ShownText shape : held) {
            Vec3 at = shape.placeIn(client.level, partialTick);
            double reach = shape.renderDistance() < 0 ? clientReach : shape.renderDistance();
            if (at != null && at.distanceToSqr(camera) <= reach * reach) {
                submit(shape, at.subtract(camera), collector, poseStack, client.font);
            }
        }
    }

    private static void submit(ShownText shape, Vec3 offset, SubmitNodeCollector collector, PoseStack poseStack,
        Font font) {
        Quaternionf turn = shape.useRotation()
            ? new Quaternionf().rotationYXZ((float) Math.toRadians(-shape.yaw()),
                (float) Math.toRadians(shape.pitch()), (float) Math.toRadians(shape.roll()))
            : PlatformRender.cameraRotation();
        Vector3f facing = turn.transform(new Vector3f(0, 0, 1));
        boolean front = !shape.useRotation()
            || facing.dot((float) -offset.x, (float) -offset.y, (float) -offset.z) >= 0;
        boolean drawsText = front || shape.textBackfaceVisible();
        boolean drawsPlate = front || shape.backfaceVisible();
        if (!drawsText && !drawsPlate) return;

        List<FormattedCharSequence> lines = font.split(shape.text(), UNWRAPPED);
        int width = lines.stream().mapToInt(font::width).max().orElse(0);
        float step = font.lineHeight + shape.lineGap();
        float height = lines.size() * step - (lines.isEmpty() ? 0 : shape.lineGap());
        float top = -height / 2f;
        float size = FONT_PIXEL * shape.scale();
        float flip = front ? 1 : -1;

        poseStack.pushPose();
        poseStack.translate(offset.x, offset.y, offset.z);
        PlatformRender.rotate(poseStack, turn);
        poseStack.scale(size * flip, -size, size * flip);
        if (drawsPlate) {
            PlatformRender.submitTextBackground(collector, poseStack, -width / 2f - 1, top - 1, width / 2f + 1,
                top + height, PLATE_DEPTH, shape.background(),
                shape.depthTest() ? Font.DisplayMode.NORMAL : Font.DisplayMode.SEE_THROUGH, FULL_BRIGHT);
        }
        Font.DisplayMode mode = shape.depthTest() ? Font.DisplayMode.POLYGON_OFFSET : Font.DisplayMode.SEE_THROUGH;
        for (int i = 0; drawsText && i < lines.size(); i++) {
            collector.submitText(poseStack, -font.width(lines.get(i)) / 2f, top + i * step, lines.get(i),
                false, mode, FULL_BRIGHT, shape.colour(), 0, 0);
        }
        poseStack.popPose();
    }
}
