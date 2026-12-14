package at.ioexception.mcaddon.client.render;

import at.ioexception.mcaddon.bedrock.fog.FogDefinition;
import at.ioexception.mcaddon.bedrock.fog.Volumetric;
import at.ioexception.mcaddon.platform.Platform;
import at.ioexception.mcaddon.registry.AddonFogs;
import net.minecraft.client.Camera;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.material.FogType;
import org.joml.Vector3f;

import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.function.Function;
import java.util.function.UnaryOperator;
import java.util.stream.IntStream;
import java.util.stream.Stream;

/**
 * The fog `/fog` left on top of this client's own stack.
 *
 * The server keeps the stack and sends the numbers, so nothing here reads a pack. What the client
 * owns is the render distance, which is what a fog written as a multiple of it is resolved against.
 */
public final class PlayerFog {
    /** The fog Bedrock gives every biome that names no other, and every setting a fog leaves out. */
    static final String WHOLE_WORLD = "minecraft:fog_default";
    private static final int BLOCKS_PER_CHUNK = 16;
    private static final int TICKS_PER_SECOND = 20;
    /**
     * The blocks of Bedrock's biome fog layer, from the camera's block: a ring of nine places 12 blocks
     * across, at the camera's height and three blocks under and over it.
     */
    private static final List<UnaryOperator<BlockPos>> LAYER = IntStream.of(0, -3, 3).boxed()
        .flatMap(rise -> Stream.of(new int[] {0, 0}, new int[] {-12, 0}, new int[] {-8, -8}, new int[] {0, -12},
                new int[] {8, -8}, new int[] {12, 0}, new int[] {8, 8}, new int[] {0, 12}, new int[] {-8, 8})
            .<UnaryOperator<BlockPos>>map(across -> camera -> camera.offset(across[0], rise, across[1])))
        .toList();
    /** The render distance fog's latest start, `R - clamp((R - 40) / 2, 4, 96)`. */
    private static final float FOG_CLAMP_OFFSET = 40;
    private static final float FOG_CLAMP_LEAST = 4;
    private static final float FOG_CLAMP_MOST = 96;

    private static FogDefinition active;
    /** What {@link #paint} last answered, which the Bedbug Vibrant pack fogs by. */
    private static FogDefinition.Medium painted;

    /** The client's game time when the camera last went under water, or -1 while it is not. */
    private static long underWaterSince = -1;

    private PlayerFog() {
    }

    public static void accept(FogDefinition fog) {
        active = fog;
    }

    public static void clear() {
        active = null;
    }

    /** Null while the player's stack is empty, which leaves the game's own fog alone. */
    public static FogDefinition active() {
        return active;
    }

    /**
     * The fog distances in blocks the last frame was painted with, or null where it kept the game's
     * own. Iris hands a shader pack its own copy of the game's fog, which {@link #paint} does not
     * reach, so the Bedbug Vibrant pack reads these through its state image.
     */
    public static FogDefinition.Medium painted() {
        return painted;
    }

    /**
     * The fog block the frame should be painted with, or null to keep what the game computed.
     *
     * Every setting is blended down Bedrock's fog stack ({@link #layered}). Lava and powder snow
     * replace the whole frame's fog. Weather is mixed over the air fog by `weather`
     * ({@link WeatherWeights#atCamera}). The mix is then held inside the render distance as Bedrock
     * holds it ({@link #held}). The biomes' air fog colour travels as environment attributes, so the
     * open air keeps the colour the game computed unless a pushed fog states one.
     *
     * @param drawn the fog the game already computed for this frame, in blocks
     */
    public static FogDefinition.Medium paint(FogType medium, ClientLevel level, BlockPos at,
        boolean fireResistant, float weather, FogDefinition.Medium drawn) {
        painted = painting(medium, level, at, fireResistant, weather, drawn);
        return painted;
    }

    private static FogDefinition.Medium painting(FogType medium, ClientLevel level, BlockPos at,
        boolean fireResistant, float weather, FogDefinition.Medium drawn) {
        if (medium != FogType.WATER) {
            underWaterSince = -1;
        } else if (underWaterSince < 0) {
            underWaterSince = level.getGameTime();
        }

        float blocks = renderDistanceBlocks();
        FogDefinition addonBottom = AddonFogs.all().get(WHOLE_WORLD);
        if (medium == FogType.LAVA) {
            return mean(level, at, fog -> fog.lava(fireResistant), drawn, blocks, addonBottom);
        }
        if (medium == FogType.POWDER_SNOW) {
            return mean(level, at, FogDefinition::powderSnow, drawn, blocks, addonBottom);
        }
        if (medium == FogType.WATER) {
            FogDefinition.Medium water = water(level, at);
            return water == null || active != null && active.water() != null ? water : drawn.reaching(water);
        }
        if (medium != FogType.NONE) return null;

        // In weather a frame the Bedbug Vibrant pack draws has no rain fog of Java's (AtmosphericRainFogMixin),
        // so a place no add-on fogs falls through to Mojang's `minecraft:fog_default` where Bedrock's
        // default visuals lie under the add-ons, as Bedrock's stack falls through to it.
        FogDefinition bottom = weather > 0 && VibrantPack.drawing() ? wholeWorld() : addonBottom;
        FogDefinition.Medium air = mean(level, at, FogDefinition::air, drawn, blocks, bottom);
        if (air != null && (active == null || active.air() == null)) air = drawn.reaching(air);
        FogDefinition.Medium weatherFog = mean(level, at, FogDefinition::weather, drawn, blocks, bottom);
        FogDefinition.Medium open = weatherFog != null && weather > 0
            ? (air == null ? drawn : air).mix(weatherFog, weather) : air;
        return open == null ? null : held(open, blocks);
    }

    /**
     * The open air's fog held inside the render distance `blocks`, as Bedrock holds it after the
     * weather mix (read from the Bedrock client 1.26.65.1): the start at no more than
     * `R - clamp((R - 40) / 2, 4, 96)`, 224 blocks at a render distance of 320, and the end between
     * nothing and `R`.
     */
    static FogDefinition.Medium held(FogDefinition.Medium fog, float blocks) {
        float latestStart = blocks - Math.clamp((blocks - FOG_CLAMP_OFFSET) / 2, FOG_CLAMP_LEAST, FOG_CLAMP_MOST);
        return new FogDefinition.Medium(fog.red(), fog.green(), fog.blue(), Math.min(fog.start(), latestStart),
            Math.clamp(fog.end(), 0, blocks), false);
    }

    /**
     * One medium of the fog distances at the camera, in blocks: the mean of the biome layer's places
     * ({@link #layered}) down to `bottom`, a place where no layer states the medium taking `drawn`. Null
     * where no place states it.
     */
    private static FogDefinition.Medium mean(ClientLevel level, BlockPos at,
        Function<FogDefinition, FogDefinition.Medium> setting, FogDefinition.Medium drawn, float blocks,
        FogDefinition bottom) {
        List<FogDefinition.Medium> places = layered(level, at, PlayerFog::addonFog, bottom, setting);
        if (places.stream().allMatch(Objects::isNull)) return null;

        return FogDefinition.Medium.mean(places.stream()
            .map(place -> place == null ? drawn : place.inBlocks(blocks))
            .toList());
    }

    /**
     * The water fog the camera is in, in blocks and cleared through its `transition_fog`, or null while
     * the camera is in no water or no add-on's fog states a water block. The water block and the
     * `transition_fog` are each blended down the fog stack on their own ({@link #layered}), as the
     * Bedrock client 1.26.65.1 resolves the transition by a getter of its own: a place whose water block
     * states no transition takes one from a layer under it. The bottom is `minecraft:fog_default` (an
     * add-on's, else Mojang's where Bedrock's default visuals lie under the add-ons), whose water block a
     * place stating none takes; a place where even that states none is left out of the mean. Bedrock
     * fogs everything under water by these distances (see VibrantPack).
     */
    public static FogDefinition.Medium water(ClientLevel level, BlockPos at) {
        if (underWaterSince < 0) return null;
        if (layered(level, at, PlayerFog::addonFog, AddonFogs.all().get(WHOLE_WORLD), FogDefinition::water).stream()
            .allMatch(Objects::isNull)) {
            return null;
        }

        float blocks = renderDistanceBlocks();
        float seconds = (level.getGameTime() - underWaterSince) / (float) TICKS_PER_SECOND;
        FogDefinition bottom = wholeWorld();
        List<FogDefinition.Medium> waters = layered(level, at, PlayerFog::addonFog, bottom, FogDefinition::water);
        List<FogDefinition.Transition> transitions = layered(level, at, PlayerFog::addonFog, bottom,
            FogDefinition::transition);
        List<FogDefinition.Medium> places = IntStream.range(0, waters.size())
            .filter(index -> waters.get(index) != null)
            .mapToObj(index -> cleared(waters.get(index), transitions.get(index), blocks, seconds))
            .toList();
        return FogDefinition.Medium.mean(places);
    }

    /**
     * The water `fog_color` of the fog in force at the camera, its bytes over 255, blended down the fog
     * stack ({@link #layered}) in bytes: a place's biome fog is an add-on's, else the one Mojang's own
     * client biome names, and the bottom is `minecraft:fog_default` (an add-on's, else Mojang's). A
     * place where no layer states a water block takes the water fog colour Java gives its biome.
     */
    public static Vector3f waterColour(ClientLevel level, Camera camera) {
        BlockPos eye = camera.blockPosition();
        List<FogDefinition.Medium> places = layered(level, eye, PlayerFog::biomeFog, wholeWorld(),
            FogDefinition::water);
        return IntStream.range(0, places.size())
            .mapToObj(index -> places.get(index) == null
                ? Platform.waterFogColour(level.getBiome(LAYER.get(index).apply(eye)))
                : colourOf(places.get(index)))
            .collect(Vector3f::new, Vector3f::add, Vector3f::add)
            .div(places.size());
    }

    /**
     * The volumetric air around the camera, blended down the fog stack ({@link #layered}) as Bedrock
     * blends its density, its coefficients and its asymmetry apart ({@link Volumetric.Volume#layered}).
     * A place's biome fog is an add-on's, else the one Mojang's own client biome names.
     */
    public static Volumetric.Volume air(ClientLevel level, BlockPos camera) {
        FogDefinition bottom = wholeWorld();
        return Volumetric.Volume.layered(
            layered(level, camera, PlayerFog::biomeFog, bottom, fog -> stated(fog, "air", Volumetric::density)),
            layered(level, camera, PlayerFog::biomeFog, bottom, fog -> stated(fog, "air", Volumetric::coefficients)),
            layered(level, camera, PlayerFog::biomeFog, bottom,
                fog -> fog.volumetric() == null ? null : fog.volumetric().statedAsymmetry("air")),
            Volumetric.Volume.FALLBACK_AIR);
    }

    /**
     * The Henyey-Greenstein asymmetry of a medium at the camera, blended down the fog stack
     * ({@link #layered}), a place where no layer states one taking `unstated`. A fog's water medium sets
     * this alone, whatever else it states.
     */
    public static float asymmetry(ClientLevel level, BlockPos camera, String medium, float unstated) {
        return (float) layered(level, camera, PlayerFog::biomeFog, wholeWorld(),
                fog -> fog.volumetric() == null ? null : fog.volumetric().statedAsymmetry(medium)).stream()
            .mapToDouble(given -> given == null ? unstated : given)
            .average()
            .orElse(unstated);
    }

    /** The blocks of Bedrock's biome fog layer round the camera's block, which its weather weight counts too. */
    static Stream<BlockPos> layer(BlockPos camera) {
        return LAYER.stream().map(offset -> offset.apply(camera));
    }

    /**
     * One setting at each of the 27 places of Bedrock's biome fog layer, read from the Bedrock client
     * 1.26.65.1: round the camera's block, at the offsets {@link #LAYER} lists, the setting of the first
     * fog stating it among the pushed fog, the place's biome fog (`placeFog`) and `bottom`, or null
     * where none does. Bedrock's stack gives each place a 27th of the biome layer and passes a share
     * whose fog states nothing down to the layer under it, so a mean of these over the places is its
     * blend.
     */
    private static <T> List<T> layered(ClientLevel level, BlockPos camera,
        Function<Holder<Biome>, FogDefinition> placeFog, FogDefinition bottom, Function<FogDefinition, T> setting) {
        return layer(camera)
            .map(place -> Stream.of(active, placeFog.apply(level.getBiome(place)), bottom)
                .filter(Objects::nonNull)
                .map(setting)
                .filter(Objects::nonNull)
                .findFirst()
                .orElse(null))
            .toList();
    }

    private static FogDefinition addonFog(Holder<Biome> biome) {
        return AddonFogs.forBiome(biome.getRegisteredName());
    }

    private static <T> T stated(FogDefinition fog, String medium, Function<Volumetric, Map<String, T>> part) {
        return fog.volumetric() == null ? null : part.apply(fog.volumetric()).get(medium);
    }

    /** `minecraft:fog_default`: an add-on's, else Mojang's where Bedrock's default visuals lie under add-ons. */
    private static FogDefinition wholeWorld() {
        FogDefinition own = AddonFogs.all().get(WHOLE_WORLD);
        return own != null ? own : VibrantSettings.active().fogs().wholeWorld();
    }

    private static FogDefinition.Medium cleared(FogDefinition.Medium stated, FogDefinition.Transition transition,
        float blocks, float seconds) {
        FogDefinition.Medium water = stated.inBlocks(blocks);
        return transition == null ? water : transition.after(seconds, water, blocks);
    }

    private static Vector3f colourOf(FogDefinition.Medium medium) {
        return new Vector3f(medium.red(), medium.green(), medium.blue());
    }

    /**
     * One volumetric medium (`air` or `water`) in a biome, or null where neither the pushed fog nor
     * that biome's fog states it. A pushed fog without that medium leaves the
     * biome's in force, as Bedrock's fog stack falls through a layer that does not state a setting.
     */
    public static Volumetric.Volume volumetric(Holder<Biome> biome, String medium) {
        Volumetric.Volume pushed = active == null || active.volumetric() == null ? null
            : active.volumetric().volume(medium);
        if (pushed != null) return pushed;

        FogDefinition own = biomeFog(biome);
        return own == null || own.volumetric() == null ? null : own.volumetric().volume(medium);
    }

    /**
     * The fog a biome names for its volumetric media: an add-on's, else the one Bedrock's own client
     * biome names where Bedrock's default visuals lie under the add-ons ({@link BiomeFogs}).
     */
    private static FogDefinition biomeFog(Holder<Biome> biome) {
        FogDefinition own = AddonFogs.forBiome(biome.getRegisteredName());
        return own != null ? own : VibrantSettings.active().fogs().of(biome.getRegisteredName());
    }

    public static float renderDistanceBlocks() {
        return Minecraft.getInstance().options.getEffectiveRenderDistance() * (float) BLOCKS_PER_CHUNK;
    }
}
