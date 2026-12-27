package at.ioexception.mcaddon.client.render;

import net.minecraft.world.phys.Vec3;
import org.joml.Matrix4f;
import org.joml.Quaternionf;
import org.joml.Vector3f;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * An emitter at a locator takes the locator's turn as its frame, and the scale of the entity or of
 * a bone never turns it. The matrix is built as the entity renderer's model space builds it.
 */
class LocatorAnchorTest {
    private static final float YAW = 90f;

    @Test
    void anEntityScaledUpKeepsItsLocatorsTurn() {
        assertTurnedAsAtRest(world(new Vector3f(2f, 2f, 2f), new Vector3f(1f, 1f, 1f)));
    }

    @Test
    void aBoneScaledUnevenlyKeepsItsLocatorsTurn() {
        assertTurnedAsAtRest(world(new Vector3f(1f, 1f, 1f), new Vector3f(1f, 3f, 0.5f)));
    }

    /**
     * The model space at a body yaw of 90 degrees and an entity scale, then a bone turned 30 degrees
     * about X and scaled along its own axes.
     */
    private static Matrix4f world(Vector3f entity, Vector3f bone) {
        return new Matrix4f().rotateY((float) Math.toRadians(180f - YAW)).scale(-1f, -1f, 1f)
            .scale(entity).rotateX((float) Math.toRadians(30f)).scale(bone);
    }

    private static void assertTurnedAsAtRest(Matrix4f scaled) {
        Quaternionf atRest = turn(world(new Vector3f(1f, 1f, 1f), new Vector3f(1f, 1f, 1f)));
        Quaternionf found = turn(scaled);
        for (Vector3f axis : new Vector3f[] {new Vector3f(1, 0, 0), new Vector3f(0, 1, 0), new Vector3f(0, 0, 1)}) {
            Vector3f wanted = atRest.transform(new Vector3f(axis));
            Vector3f got = found.transform(new Vector3f(axis));
            assertTrue(wanted.distance(got) < 1e-5f, "the locator's " + axis + " axis points " + got
                + " where the unscaled locator's points " + wanted);
        }
    }

    private static Quaternionf turn(Matrix4f world) {
        return new Quaternionf(AddonEmitters.Anchor.atLocator(Vec3.ZERO, world, 0f).turn());
    }
}
