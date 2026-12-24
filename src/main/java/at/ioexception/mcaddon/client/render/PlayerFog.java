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
    private static final float NANOS_PER_SECOND = 1e9f;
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

    /**
     * The water fog's own end limit is the render distance less `clamp(R / 2, 48, 160)`, plus this, read
     * from the Bedrock client 1.26.65.1.
     */
    private static final float WATER_FOG_LIMIT_BACK = 36;
    private static final float WATER_FOG_LIMIT_LEAST = 48;
    private static final float WATER_FOG_LIMIT_MOST = 160;
    /** The water fog reaches a third as far at this depth under where the camera went in, and further down. */
    private static final float DEEPEST = 40;
    /** The depth under where the camera went in at which the water fog would reach nothing. */
    private static final float SHRINK_DEPTH = 60;
    /** How far an eased fog setting moves toward its target once a drawn frame, read from the Bedrock client. */
    private static final float EASE_PER_FRAME = 0.01f;

    private static FogDefinition active;
    /** What {@link #paint} last answered, which the Bedbug Vibrant pack fogs by. */
    private static FogDefinition.Medium painted;
    /** Before 26 nothing reports the drawn fog, so it stays unbounded. */
    private static float drawnEnd = Float.POSITIVE_INFINITY;

    /** The seconds of real time the camera has been under water, counted a drawn frame at a time, or -1. */
    private static float secondsUnder = -1;
    /** The height the water fog shrinks from: the camera's eye as it went under, or the sea where that lies higher. */
    private static float wentUnderAt;

    /** Whether the fog settings follow their targets a little each frame, as Bedrock's do, or take them at once. */
    private static boolean easing = !"false".equals(System.getProperty("mcaddon.easeFog"));
    /** The drawn frames counted so far, which {@link #paint} eases by. */
    private static long frames;
    private static long paintedFrame = -1;
    private static FogType paintedMedium;
    private static long lastFrameNanos;
    /** The seconds of real time between the last two drawn frames. */
    private static float frameSeconds;
    private static final FollowedFog FOLLOWED = new FollowedFog();
    private static Volumetric.Volume easedAir;
    private static FogType easedAirMedium;
    private static ClientLevel easedLevel;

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

    /** Takes the end in blocks of the fog the frame is drawn with, painted here or the game's own. */
    public static void drawnTo(float end) {
        drawnEnd = end;
    }

    /** Where the fog of the last frame ended, in blocks. */
    public static float drawnEnd() {
        return drawnEnd;
    }

    /**
     * The fog block the frame should be painted with, or null to keep what the game computed.
     *
     * It follows the fog in force as {@link FollowedFog} says, and takes it at once while the easing
     * is off.
     *
     * Every setting is blended down Bedrock's fog stack ({@link #layered}). Lava and powder snow
     * replace the whole frame's fog. Weather is mixed over the air fog by `weather`
     * ({@link WeatherWeights#atCamera}). The followed fog is then held inside the render distance, or
     * the water's own limit, as Bedrock holds it ({@link #held}). The biomes' air fog colour travels as
     * environment attributes, so the open air keeps the colour the game computed unless a pushed fog
     * states one.
     *
     * @param drawn the fog the game already computed for this frame, in blocks
     */
    public static FogDefinition.Medium paint(FogType medium, ClientLevel level, BlockPos at,
        boolean fireResistant, float weather, FogDefinition.Medium drawn) {
        boolean newFrame = frames != paintedFrame;
        paintedFrame = frames;
        countUnderWater(medium, level, newFrame);
        FogDefinition.Medium target = painting(medium, level, at, fireResistant, weather, drawn);
        paintedMedium = medium;
        float blocks = renderDistanceBlocks();
        painted = easing ? FOLLOWED.follow(medium, target, newFrame, frameSeconds, blocks)
            : FOLLOWED.take(medium, target, blocks);
        return painted;
    }

    /**
     * Counts the real time the camera has been under water, as the Bedrock client 1.26.65.1 counts the
     * clock of a water fog's `transition_fog`: from nothing on the first frame in water, adding each drawn
     * frame's seconds after it.
     */
    private static void countUnderWater(FogType medium, ClientLevel level, boolean newFrame) {
        if (medium != FogType.WATER) {
            secondsUnder = -1;
        } else if (secondsUnder < 0) {
            secondsUnder = 0;
            wentUnderAt = Math.max(level.getSeaLevel(), (float) Platform.cameraPosition().y);
        } else if (newFrame) {
            secondsUnder += frameSeconds;
        }
    }

    /** The seconds of real time the camera has been under water, or -1 while it is not. */
    public static float secondsUnderWater() {
        return secondsUnder;
    }

    /**
     * The seconds the water's transition has run: the real time under water, nothing before the first
     * frame in water counted it, and the whole transition while the easing is off.
     */
    private static float transitionSeconds() {
        return easing ? Math.max(secondsUnder, 0) : Float.POSITIVE_INFINITY;
    }

    /**
     * Moves the eased fog settings on one drawn frame: the volumetric air follows the air in force a
     * hundredth of the way, read from the Bedrock client 1.26.65.1, and takes it at once in a new level,
     * when the camera goes into or out of a fluid, and while the volumetric fog is off.
     */
    public static void frame() {
        frames++;
        long now = System.nanoTime();
        frameSeconds = lastFrameNanos == 0 ? 0 : (now - lastFrameNanos) / NANOS_PER_SECOND;
        lastFrameNanos = now;
        Minecraft client = Minecraft.getInstance();
        if (client.level != easedLevel) FOLLOWED.forget();
        if (client.level == null || !VibrantVisuals.VOLUMETRIC_FOG.on()) {
            easedAir = null;
            easedLevel = client.level;
            return;
        }
        Camera camera = Platform.mainCamera(client);
        FogType medium = Platform.fogType(camera);
        Volumetric.Volume target = air(client.level, camera.blockPosition());
        easedAir = !easing || easedAir == null || client.level != easedLevel || medium != easedAirMedium
            ? target : easedAir.toward(target, EASE_PER_FRAME);
        easedAirMedium = medium;
        easedLevel = client.level;
    }

    /** The seconds of real time between the last two drawn frames. */
    public static float frameSeconds() {
        return frameSeconds;
    }

    /** The volumetric air as the frame draws it, eased toward {@link #air}, or null while the fog is off. */
    public static Volumetric.Volume easedAir() {
        return easedAir;
    }

    /**
     * Turns the easing of {@link #paint} and {@link #easedAir} on or off. Off, every fog setting is taken
     * at once and a water fog's transition is over as the camera goes under.
     */
    public static void easing(boolean on) {
        easing = on;
    }

    private static FogDefinition.Medium painting(FogType medium, ClientLevel level, BlockPos at,
        boolean fireResistant, float weather, FogDefinition.Medium drawn) {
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
        return open;
    }

    /**
     * A fog held inside its end limit `limit`, as Bedrock holds the eased fog as it hands it to the GPU
     * (read from the Bedrock client 1.26.65.1): the start at no more than `E - clamp((E - 40) / 2, 4, 96)` and the end
     * between nothing and `E`. In the open air `E` is the render distance, so the start is held to 224
     * blocks at a render distance of 320; under water it is {@link #waterEndLimit}.
     */
    static FogDefinition.Medium held(FogDefinition.Medium fog, float limit) {
        float latestStart = limit - Math.clamp((limit - FOG_CLAMP_OFFSET) / 2, FOG_CLAMP_LEAST, FOG_CLAMP_MOST);
        return new FogDefinition.Medium(fog.red(), fog.green(), fog.blue(), Math.min(fog.start(), latestStart),
            Math.clamp(fog.end(), 0, limit), false);
    }

    /**
     * The end limit of the water fog at the render distance `blocks`, read from the Bedrock client
     * 1.26.65.1: `R - clamp(R / 2, 48, 160) + 36`, 196 blocks at a render distance of 320.
     */
    static float waterEndLimit(float blocks) {
        return blocks - Math.clamp(blocks / 2, WATER_FOG_LIMIT_LEAST, WATER_FOG_LIMIT_MOST) + WATER_FOG_LIMIT_BACK;
    }

    /**
     * The share of its distances the water fog keeps with the eye at `eyeHeight`, read from the Bedrock
     * client 1.26.65.1: `1 - d / 60`, `d` being how far the eye's block lies under where the camera went
     * in (or under the sea, where that lies higher), whole for no depth and a third from 40 blocks down.
     */
    static float depthShare(float wentUnderAt, double eyeHeight) {
        float depth = wentUnderAt - (float) Math.floor(eyeHeight);
        if (depth <= 0) return 1;
        return depth >= DEEPEST ? 1 / 3f : 1 - depth / SHRINK_DEPTH;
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
     * place stating none takes; a place where even that states none is left out of the mean. The
     * transition counts the real time the camera has been under water. They shrink with the camera's
     * depth ({@link #depthShare}). This is the target the drawn water fog follows, which is held inside
     * {@link #waterEndLimit} as it is drawn ({@link FollowedFog}).
     */
    private static FogDefinition.Medium water(ClientLevel level, BlockPos at) {
        if (secondsUnder < 0) return null;
        if (layered(level, at, PlayerFog::addonFog, AddonFogs.all().get(WHOLE_WORLD), FogDefinition::water).stream()
            .allMatch(Objects::isNull)) {
            return null;
        }

        float blocks = renderDistanceBlocks();
        float seconds = transitionSeconds();
        FogDefinition bottom = wholeWorld();
        List<FogDefinition.Medium> waters = layered(level, at, PlayerFog::addonFog, bottom, FogDefinition::water);
        List<FogDefinition.Transition> transitions = layered(level, at, PlayerFog::addonFog, bottom,
            FogDefinition::transition);
        List<FogDefinition.Medium> places = IntStream.range(0, waters.size())
            .filter(index -> waters.get(index) != null)
            .mapToObj(index -> cleared(waters.get(index), transitions.get(index), blocks, seconds))
            .toList();
        return FogDefinition.Medium.mean(places).scaled(depthShare(wentUnderAt, Platform.cameraPosition().y));
    }

    /**
     * The water fog distances Bedbug Vibrant fogs everything under water by: the ones the last frame
     * was drawn with while it was drawn in water, else the water fog in force, held inside
     * {@link #waterEndLimit}. Null where no add-on's fog states a water block or the camera is out of
     * the water.
     */
    public static FogDefinition.Medium shownWater(ClientLevel level, BlockPos at) {
        FogDefinition.Medium target = water(level, at);
        if (target == null) return null;
        return painted != null && paintedMedium == FogType.WATER ? painted
            : held(target, waterEndLimit(renderDistanceBlocks()));
    }

    /**
     * The water `fog_color` of the fog in force at the camera, its bytes over 255, blended down the fog
     * stack ({@link #layered}) in bytes: a place's biome fog is an add-on's, else the one Mojang's own
     * client biome names, and the bottom is `minecraft:fog_default` (an add-on's, else Mojang's). A
     * place's water colour is mixed from its `transition_fog` start as the water fog distances are. A
     * place where no layer states a water block takes the water fog colour Java gives its biome.
     */
    public static Vector3f waterColour(ClientLevel level, Camera camera) {
        BlockPos eye = camera.blockPosition();
        FogDefinition bottom = wholeWorld();
        List<FogDefinition.Medium> places = layered(level, eye, PlayerFog::biomeFog, bottom, FogDefinition::water);
        List<FogDefinition.Transition> transitions = layered(level, eye, PlayerFog::biomeFog, bottom,
            FogDefinition::transition);
        float blocks = renderDistanceBlocks();
        float seconds = transitionSeconds();
        return IntStream.range(0, places.size())
            .mapToObj(index -> places.get(index) == null
                ? Platform.waterFogColour(level.getBiome(LAYER.get(index).apply(eye)))
                : colourOf(cleared(places.get(index), transitions.get(index), blocks, seconds)))
            .collect(Vector3f::new, Vector3f::add, Vector3f::add)
            .div(places.size());
    }

    /**
     * The volumetric air around the camera, blended down the fog stack ({@link #layered}) as Bedrock
     * blends its density, its coefficients and its asymmetry apart ({@link Volumetric.Volume#layered}).
     * A place's biome fog is an add-on's, else the one Mojang's own client biome names. The density
     * record is the air's mixed toward the weather's by the weather weight ({@link WeatherWeights}), as
     * the Bedrock client 1.26.65.1 mixes them in air.
     */
    public static Volumetric.Volume air(ClientLevel level, BlockPos camera) {
        FogDefinition bottom = wholeWorld();
        Volumetric.Volume air = Volumetric.Volume.layered(
            layered(level, camera, PlayerFog::biomeFog, bottom, fog -> stated(fog, "air", Volumetric::density)),
            layered(level, camera, PlayerFog::biomeFog, bottom, fog -> stated(fog, "air", Volumetric::coefficients)),
            layered(level, camera, PlayerFog::biomeFog, bottom,
                fog -> fog.volumetric() == null ? null : fog.volumetric().statedAsymmetry("air")),
            Volumetric.Volume.FALLBACK_AIR);
        Volumetric.Density weather = Volumetric.Density.layered(
            layered(level, camera, PlayerFog::biomeFog, bottom, fog -> stated(fog, "weather", Volumetric::density)),
            Volumetric.Volume.FALLBACK_WEATHER);
        return air.withDensity(air.density().mix(weather, WeatherWeights.weight()));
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
