package at.ioexception.mcaddon.client.render;

import net.minecraft.util.RandomSource;
import org.joml.Matrix3f;
import org.joml.Vector2f;
import org.joml.Vector3f;

import java.util.ArrayList;
import java.util.List;

/**
 * Java's star field as the sky probe of the Bedbug Vibrant pack holds it: an octahedral map, in the
 * frame the stars are laid out in before Java turns them with `STAR_ANGLE`, whose texels hold the light
 * of the stars over them.
 *
 * The stars are the ones `SkyRenderer.buildStars` lays out (seed 10842, 1500 tries, a quad of half
 * width 0.15 to 0.25 at a distance of 100, turned at random about the way to it), each with the alpha
 * `gbuffers_skybasic.vsh` gives it from its index. A texel holds the sum of each star's alpha times the
 * share of the texel the star covers, so the map holds the same light as the stars in the frame.
 */
public final class StarMap {
    public static final int SIZE = 256;
    private static final long SEED = 10842L;
    private static final int TRIES = 1500;
    private static final float DISTANCE = 100;
    /** Points a side each texel is tested at. */
    private static final int SAMPLES = 8;
    /** Texels either side of a star's middle that are tested. */
    private static final int REACH = 2;

    private StarMap() {
    }

    // `untwist` turns a place on the star's plane, from its middle, into the quad's own frame.
    record Star(Vector3f centre, Matrix3f untwist, float halfWidth, float alpha) {
        /** The solid angle the star covers. */
        float solidAngle() {
            float side = 2 * halfWidth / DISTANCE;
            return side * side;
        }

        /** Whether the way `direction` meets the star's quad. */
        boolean covers(Vector3f direction) {
            float along = direction.dot(centre);
            if (along <= 0) return false;
            Vector3f onPlane = new Vector3f(direction).mul(DISTANCE * DISTANCE / along).sub(centre);
            Vector3f local = untwist.transform(onPlane);
            return Math.abs(local.x) <= halfWidth && Math.abs(local.y) <= halfWidth;
        }
    }

    static List<Star> stars() {
        RandomSource random = RandomSource.createThreadLocalInstance(SEED);
        List<Star> stars = new ArrayList<>();
        for (int i = 0; i < TRIES; i++) {
            float x = random.nextFloat() * 2 - 1;
            float y = random.nextFloat() * 2 - 1;
            float z = random.nextFloat() * 2 - 1;
            float halfWidth = 0.15f + random.nextFloat() * 0.1f;
            float lengthSquared = x * x + y * y + z * z;
            if (lengthSquared <= 0.010000001f || lengthSquared >= 1) continue;
            Vector3f centre = new Vector3f(x, y, z).normalize(DISTANCE);
            float spin = (float) (random.nextDouble() * Math.PI * 2);
            Matrix3f turn = new Matrix3f().rotateTowards(new Vector3f(centre).negate(), new Vector3f(0, 1, 0))
                .rotateZ(-spin);
            stars.add(new Star(centre, turn.transpose(), halfWidth, alpha(stars.size())));
        }
        return stars;
    }

    /** The alpha out of one `gbuffers_skybasic.vsh` gives the star drawn `index`th, 178 to 254 out of 255. */
    static float alpha(int index) {
        int hash = index * 747796405 + (int) 2891336453L;
        hash = ((hash >>> ((hash >>> 28) + 4)) ^ hash) * 277803737;
        return (178 + Integer.remainderUnsigned((hash >>> 22) ^ hash, 77)) / 255f;
    }

    /** Each texel's star light, row by row, as an alpha of one would light a whole texel. */
    public static float[] texels() {
        float[] light = new float[SIZE * SIZE];
        for (Star star : stars()) {
            Vector2f middle = octahedral(new Vector3f(star.centre()).normalize()).mul(SIZE);
            int column = (int) Math.floor(middle.x);
            int row = (int) Math.floor(middle.y);
            for (int down = Math.max(row - REACH, 0); down <= Math.min(row + REACH, SIZE - 1); down++) {
                for (int across = Math.max(column - REACH, 0); across <= Math.min(column + REACH, SIZE - 1); across++) {
                    light[down * SIZE + across] += star.alpha() * covered(star, across, down);
                }
            }
        }
        return light;
    }

    /** The sum of each star's alpha times its solid angle, over the whole sphere. */
    public static float meanLight() {
        return (float) (stars().stream().mapToDouble(star -> star.alpha() * star.solidAngle()).sum() / (4 * Math.PI));
    }

    private static float covered(Star star, int across, int down) {
        int hits = 0;
        for (int i = 0; i < SAMPLES; i++) {
            for (int j = 0; j < SAMPLES; j++) {
                Vector2f within = new Vector2f(across + (i + 0.5f) / SAMPLES, down + (j + 0.5f) / SAMPLES).div(SIZE);
                if (star.covers(fromOctahedral(within))) hits++;
            }
        }
        return hits / (float) (SAMPLES * SAMPLES);
    }

    /** Where on the map `direction` lies, each axis from 0 to 1, as `octahedral` in the pack's `common.glsl`. */
    static Vector2f octahedral(Vector3f direction) {
        Vector3f folded = new Vector3f(direction).div(Math.abs(direction.x) + Math.abs(direction.y)
            + Math.abs(direction.z));
        Vector2f onMap = folded.z >= 0 ? new Vector2f(folded.x, folded.y)
            : new Vector2f((1 - Math.abs(folded.y)) * Math.signum(folded.x),
                (1 - Math.abs(folded.x)) * Math.signum(folded.y));
        return onMap.mul(0.5f).add(0.5f, 0.5f);
    }

    /** The direction at a place on the map, as `fromOctahedral` in the pack's `common.glsl`. */
    public static Vector3f fromOctahedral(Vector2f within) {
        float x = within.x * 2 - 1;
        float y = within.y * 2 - 1;
        float z = 1 - Math.abs(x) - Math.abs(y);
        if (z < 0) {
            float foldedX = (1 - Math.abs(y)) * Math.signum(x);
            y = (1 - Math.abs(x)) * Math.signum(y);
            x = foldedX;
        }
        return new Vector3f(x, y, z).normalize();
    }
}
