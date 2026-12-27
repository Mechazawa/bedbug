package at.ioexception.mcaddon.bedrock.model;

import net.minecraft.core.Direction;
import org.joml.Quaternionf;
import org.joml.Vector3f;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Function;

/**
 * Converts a Bedrock model into quads in Java Edition model space.
 *
 * The two formats differ in exactly one way that matters: Bedrock measures Y upward from the
 * entity's feet, Java measures it downward from a point 24 pixels above them. Everything else,
 * including the box texture layout, is the same, which is why a vanilla villager and this pack's
 * villager come out identical when converted.
 */
public final class GeometryBaker {
    /** Java model space puts its origin this far above the feet, with Y increasing downward. */
    private static final float MODEL_ORIGIN_HEIGHT = 24f;

    /** The six faces of a cube, named by which end of an axis they sit on. */
    private enum Face {
        MIN_X(new Vector3f(-1, 0, 0)),
        MAX_X(new Vector3f(1, 0, 0)),
        MIN_Y(new Vector3f(0, -1, 0)),
        MAX_Y(new Vector3f(0, 1, 0)),
        MIN_Z(new Vector3f(0, 0, -1)),
        MAX_Z(new Vector3f(0, 0, 1));

        final Vector3f normal;

        Face(Vector3f normal) {
            this.normal = normal;
        }
    }

    private GeometryBaker() {
    }

    /**
     * Which geometric face a Bedrock face name textures.
     *
     * Bedrock names a face by the axis direction it points along: east is +X, up is +Y, north is
     * -Z. Only the Y pair swaps on the way over, because that is the axis this conversion flips.
     */
    private static Face faceOf(Direction bedrockName) {
        return switch (bedrockName) {
            case UP -> Face.MIN_Y;
            case DOWN -> Face.MAX_Y;
            case NORTH -> Face.MIN_Z;
            case SOUTH -> Face.MAX_Z;
            case EAST -> Face.MAX_X;
            case WEST -> Face.MIN_X;
        };
    }

    /**
     * The geometry in Java model space. `textures` answers a texture mesh's texture name with which of
     * that texture's texels are drawn, or null where there is no such texture, which leaves the mesh out.
     */
    public static BakedGeometry bake(BedrockGeometry geometry, Function<String, TexelMask> textures) {
        Map<String, List<BedrockBone>> childrenOf = new HashMap<>();
        List<BedrockBone> roots = new ArrayList<>();

        for (BedrockBone bone : geometry.bones()) {
            if (bone.parent() == null) roots.add(bone);
            else childrenOf.computeIfAbsent(bone.parent(), name -> new ArrayList<>()).add(bone);
        }

        Map<String, BakedBone> byName = new HashMap<>();
        List<BakedBone> bakedRoots = new ArrayList<>();
        for (BedrockBone root : roots) {
            bakedRoots.add(bakeBone(root, geometry, textures, childrenOf, byName, new Vector3f()));
        }

        return new BakedGeometry(List.copyOf(bakedRoots), Map.copyOf(byName));
    }

    private static BakedBone bakeBone(
        BedrockBone bone,
        BedrockGeometry geometry,
        Function<String, TexelMask> textures,
        Map<String, List<BedrockBone>> childrenOf,
        Map<String, BakedBone> byName,
        Vector3f parentPivot
    ) {
        Vector3f pivot = toModelSpace(bone.pivot());

        List<BakedQuad> quads = new ArrayList<>();
        if (!bone.neverRender()) {
            for (BedrockCube cube : bone.cubes()) quads.addAll(bakeCube(cube, pivot, geometry));
            for (BedrockTextureMesh mesh : bone.textureMeshes()) {
                TexelMask mask = textures.apply(mesh.texture());
                if (mask != null) quads.addAll(bakeTextureMesh(mesh, mask, pivot, geometry));
            }
        }

        List<BakedBone> children = new ArrayList<>();
        for (BedrockBone child : childrenOf.getOrDefault(bone.name(), List.of())) {
            children.add(bakeBone(child, geometry, textures, childrenOf, byName, pivot));
        }

        Map<String, BakedLocator> locators = new HashMap<>();
        bone.locators().forEach((name, locator) -> locators.put(name, new BakedLocator(
            toModelSpace(locator.offset()).sub(pivot), rotationOf(locator.rotation()),
            locator.ignoresInheritedScale())));

        // A Java model part is positioned relative to its parent, so the absolute pivot becomes an offset.
        BakedBone baked = new BakedBone(
            bone.name(),
            new Vector3f(pivot).sub(parentPivot),
            toModelRotation(bone.rotation()),
            bone.binding(),
            List.copyOf(quads),
            List.copyOf(children),
            Map.copyOf(locators));
        byName.put(bone.name(), baked);
        return baked;
    }

    private static List<BakedQuad> bakeCube(BedrockCube cube, Vector3f bonePivot, BedrockGeometry geometry) {
        float inflate = cube.inflate();
        float minX = cube.origin().x - inflate;
        float maxX = cube.origin().x + cube.size().x + inflate;
        float minZ = cube.origin().z - inflate;
        float maxZ = cube.origin().z + cube.size().z + inflate;

        // The Y axis flips, so the Bedrock top edge becomes the Java minimum.
        float minY = MODEL_ORIGIN_HEIGHT - (cube.origin().y + cube.size().y + inflate);
        float maxY = MODEL_ORIGIN_HEIGHT - (cube.origin().y - inflate);

        boolean mirror = cube.mirror();
        if (mirror) {
            float swap = minX;
            minX = maxX;
            maxX = swap;
        }

        Vector3f[] corners = corners(minX, minY, minZ, maxX, maxY, maxZ);
        Quaternionf cubeRotation = null;
        if (cube.isRotated()) {
            Vector3f cubePivot = toModelSpace(cube.pivot());
            cubeRotation = rotationOf(cube.rotation());
            for (Vector3f corner : corners) {
                corner.sub(cubePivot).rotate(cubeRotation).add(cubePivot);
            }
        }
        for (Vector3f corner : corners) corner.sub(bonePivot);

        Map<Face, float[]> rectangles = rectangles(cube, geometry);
        List<BakedQuad> quads = new ArrayList<>();
        for (Map.Entry<Face, float[]> entry : rectangles.entrySet()) {
            quads.add(quad(entry.getKey(), entry.getValue(), corners, geometry.textureWidth(),
                geometry.textureHeight(), mirror, cubeRotation));
        }
        return quads;
    }

    /** How far inside its texel a side face samples, which keeps the neighbouring texel out of it. */
    private static final float SIDE_INSET = 0.1f;

    /**
     * A voxel per drawn texel, keeping the faces that can be seen: both broad faces of every voxel
     * and a side wherever the texel beside it is not drawn.
     *
     * That is the shape Java's item extrusion builds, except that the broad faces are cut per texel
     * rather than spanning the texture, so a material without an alpha test draws the texels alone.
     * Each face samples the texel it stands for, in the texture the mask was read from.
     */
    static List<BakedQuad> bakeTextureMesh(BedrockTextureMesh mesh, TexelMask mask, Vector3f bonePivot,
        BedrockGeometry geometry) {
        float texelWidth = geometry.textureWidth() / (float) mask.width();
        Vector3f texel = new Vector3f(texelWidth, mesh.pixelDepth() ? 1f : texelWidth,
            geometry.textureHeight() / (float) mask.height()).mul(mesh.scale());
        Quaternionf rotation = rotationOf(mesh.rotation());
        Vector3f origin = new Vector3f(
            mesh.position().x - bonePivot.x, mesh.position().y, mesh.position().z - bonePivot.z);

        List<BakedQuad> quads = new ArrayList<>();
        for (int y = 0; y < mask.height(); y++) {
            for (int x = 0; x < mask.width(); x++) {
                if (!mask.drawn(x, y)) continue;

                Vector3f[] corners = corners(x * texel.x, 0, y * texel.z,
                    (x + 1) * texel.x, texel.y, (y + 1) * texel.z);
                for (Vector3f corner : corners) corner.sub(mesh.localPivot()).rotate(rotation).add(origin);

                float[] broad = {x, y, x + 1, y + 1, 0};
                float[] side = {x + SIDE_INSET, y + SIDE_INSET, x + 1 - SIDE_INSET, y + 1 - SIDE_INSET, 0};
                for (Face face : Face.values()) {
                    boolean shows = face.normal.y != 0
                        || !mask.drawn(x + (int) face.normal.x, y + (int) face.normal.z);
                    if (shows) {
                        quads.add(quad(face, face.normal.y != 0 ? broad : side, corners, mask.width(),
                            mask.height(), false, rotation));
                    }
                }
            }
        }
        return quads;
    }

    /**
     * The eight corners, ordered so an index reads as a bit pattern: bit 0 is X, bit 1 is Y,
     * bit 2 is Z, each set meaning the maximum end of that axis.
     */
    private static Vector3f[] corners(float minX, float minY, float minZ, float maxX, float maxY, float maxZ) {
        Vector3f[] corners = new Vector3f[8];
        for (int index = 0; index < 8; index++) {
            corners[index] = new Vector3f(
                (index & 1) == 0 ? minX : maxX,
                (index & 2) == 0 ? minY : maxY,
                (index & 4) == 0 ? minZ : maxZ);
        }
        return corners;
    }

    /**
     * The four corners of a face, wound so the texture's top left lands on the first vertex, which
     * is the order the UV rectangle is then applied in.
     */
    private static int[] cornerIndices(Face face) {
        return switch (face) {
            case MIN_Y -> new int[]{5, 4, 0, 1};
            case MAX_Y -> new int[]{3, 2, 6, 7};
            case MAX_X -> new int[]{5, 1, 3, 7};
            case MIN_X -> new int[]{0, 4, 6, 2};
            case MIN_Z -> new int[]{1, 0, 2, 3};
            case MAX_Z -> new int[]{4, 5, 7, 6};
        };
    }

    private static BakedQuad quad(
        Face face, float[] rectangle, Vector3f[] corners, float texWidth, float texHeight,
        boolean mirror, Quaternionf cubeRotation
    ) {
        int[] indices = cornerIndices(face);

        float uMin = rectangle[0] / texWidth;
        float vMin = rectangle[1] / texHeight;
        float uMax = rectangle[2] / texWidth;
        float vMax = rectangle[3] / texHeight;

        // The winding above puts the texture's top right on the first vertex, as vanilla does.
        float[][] coordinates = {{uMax, vMin}, {uMin, vMin}, {uMin, vMax}, {uMax, vMax}};
        rotateCoordinates(coordinates, (int) rectangle[4]);

        BakedVertex[] vertices = new BakedVertex[4];
        for (int corner = 0; corner < 4; corner++) {
            Vector3f position = corners[indices[corner]];
            vertices[corner] = new BakedVertex(
                position.x, position.y, position.z, coordinates[corner][0], coordinates[corner][1]);
        }
        if (mirror) reverse(vertices);

        Vector3f normal = new Vector3f(face.normal);
        if (mirror) normal.mul(face == Face.MIN_X || face == Face.MAX_X ? -1 : 1);
        if (cubeRotation != null) normal.rotate(cubeRotation);

        return new BakedQuad(vertices, normal);
    }

    /** A face may declare its texture turned in ninety degree steps. */
    private static void rotateCoordinates(float[][] coordinates, int degrees) {
        int steps = Math.floorMod(degrees / 90, 4);
        for (int step = 0; step < steps; step++) {
            float[] first = coordinates[0];
            coordinates[0] = coordinates[1];
            coordinates[1] = coordinates[2];
            coordinates[2] = coordinates[3];
            coordinates[3] = first;
        }
    }

    private static void reverse(BakedVertex[] vertices) {
        for (int index = 0; index < vertices.length / 2; index++) {
            BakedVertex swap = vertices[index];
            vertices[index] = vertices[vertices.length - 1 - index];
            vertices[vertices.length - 1 - index] = swap;
        }
    }

    /** Each face's texture rectangle as {uMin, vMin, uMax, vMax, rotation}. */
    private static Map<Face, float[]> rectangles(BedrockCube cube, BedrockGeometry geometry) {
        Map<Face, float[]> rectangles = new HashMap<>();

        if (cube.uv() instanceof CubeUv.PerFace perFace) {
            for (Map.Entry<Direction, FaceUv> entry : perFace.faces().entrySet()) {
                FaceUv uv = entry.getValue();
                // Bedrock leaves out a face whose patch has no area, which is how a plane is drawn.
                if (uv.width() == 0 || uv.height() == 0) continue;
                rectangles.put(faceOf(entry.getKey()), new float[]{
                    uv.u(), uv.v(), uv.u() + uv.width(), uv.v() + uv.height(), uv.rotation()});
            }
            return rectangles;
        }

        CubeUv.Box box = (CubeUv.Box) cube.uv();
        float width = cube.size().x;
        float height = cube.size().y;
        float depth = cube.size().z;
        float u = box.u();
        float v = box.v();

        rectangles.put(Face.MIN_Y, new float[]{u + depth, v, u + depth + width, v + depth, 0});
        // The bottom face is laid out upside down, which is a quirk of the vanilla box unwrap.
        rectangles.put(Face.MAX_Y, new float[]{u + depth + width, v + depth, u + depth + width * 2, v, 0});
        rectangles.put(Face.MIN_X, new float[]{u, v + depth, u + depth, v + depth + height, 0});
        rectangles.put(Face.MIN_Z, new float[]{u + depth, v + depth, u + depth + width, v + depth + height, 0});
        rectangles.put(Face.MAX_X,
            new float[]{u + depth + width, v + depth, u + depth * 2 + width, v + depth + height, 0});
        rectangles.put(Face.MAX_Z, new float[]{
            u + depth * 2 + width, v + depth, u + depth * 2 + width * 2, v + depth + height, 0});
        return rectangles;
    }

    /** A cube's or a texture mesh's rotation, turned the way it turns about its pivot in model space. */
    private static Quaternionf rotationOf(Vector3f degrees) {
        Vector3f angles = toModelRotation(degrees);
        return new Quaternionf().rotationZYX(angles.z, angles.y, angles.x);
    }

    private static Vector3f toModelSpace(Vector3f bedrock) {
        return new Vector3f(bedrock.x, MODEL_ORIGIN_HEIGHT - bedrock.y, bedrock.z);
    }

    /** A point of a baked model, in pixels, back in the space the pack wrote its geometry in. */
    public static Vector3f toBedrockSpace(Vector3f model) {
        return new Vector3f(model.x, MODEL_ORIGIN_HEIGHT - model.y, model.z);
    }

    /** A turn of a baked model, in radians, back in the degrees and the sense the pack writes. */
    public static Vector3f toBedrockRotation(Vector3f radians) {
        return new Vector3f(
            (float) Math.toDegrees(radians.x),
            (float) Math.toDegrees(-radians.y),
            (float) Math.toDegrees(radians.z));
    }

    /**
     * Bedrock states rotations in degrees with the opposite sign convention to Java. Combined with
     * the flipped Y axis, X and Z come through unchanged and only Y turns the other way.
     */
    private static Vector3f toModelRotation(Vector3f degrees) {
        return new Vector3f(
            (float) Math.toRadians(degrees.x),
            (float) Math.toRadians(-degrees.y),
            (float) Math.toRadians(degrees.z));
    }
}
