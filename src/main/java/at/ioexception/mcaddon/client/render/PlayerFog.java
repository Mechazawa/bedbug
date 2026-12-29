package at.ioexception.mcaddon.client.render;

import at.ioexception.mcaddon.bedrock.fog.FogDefinition;
import at.ioexception.mcaddon.bedrock.fog.Volumetric;
import at.ioexception.mcaddon.client.ClientSession;
import at.ioexception.mcaddon.platform.PlatformRender;
import at.ioexception.mcaddon.registry.AddonFogs;
import net.minecraft.client.Camera;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.material.FogType;
import org.joml.Vector3f;

import java.nio.FloatBuffer;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.function.Function;
import java.util.function.UnaryOperator;
import java.util.stream.IntStream;
import java.util.stream.Stream;

/**
 * The fog this client paints: Bedrock's fog stack, from the fog `/fog` left on top of the player's own
 * stack ({@link ClientSession#fog}) down to the biomes' fogs, eased and held as Bedrock draws it.
 *
 * The server keeps the player's stack and sends its top, so the client owns only the render distance,
 * which is what a fog written as a multiple of it is resolved against.
 */
public final class PlayerFog {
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
            wentUnderAt = Math.max(level.getSeaLevel(), (float) PlatformRender.cameraPosition().y);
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
        Camera camera = PlatformRender.mainCamera(client);
        FogType medium = PlatformRender.fogType(camera);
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
        if (medium == FogType.LAVA) return mean(level, at, fog -> fog.lava(fireResistant), blocks, false);
        if (medium == FogType.POWDER_SNOW) return mean(level, at, FogDefinition::powderSnow, blocks, false);
        if (medium == FogType.WATER) {
            FogDefinition.Medium water = water(level, at);
            FogDefinition pushed = ClientSession.current().fog();
            return water == null || pushed != null && pushed.water() != null ? water : drawn.reaching(water);
        }
        if (medium != FogType.NONE) return null;

        // In weather a frame the Bedbug Vibrant pack draws has no rain fog of Java's (AtmosphericRainFogMixin),
        // so the stack is blended down to its bottom whatever the add-ons state, as Bedrock's always is.
        boolean raining = weather > 0 && VibrantPack.drawing();
        FogDefinition.Medium air = mean(level, at, FogDefinition::air, blocks, raining);
        FogDefinition pushed = ClientSession.current().fog();
        if (air != null && (pushed == null || pushed.air() == null)) air = drawn.reaching(air);
        FogDefinition.Medium weatherFog = mean(level, at, FogDefinition::weather, blocks, raining);
        return weatherFog != null && weather > 0 ? (air == null ? drawn : air).mix(weatherFog, weather) : air;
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
     * ({@link #layered}). Null where neither a pushed fog nor an add-on's fog at any place states the
     * medium, which leaves the game's own fog, unless `regardless`.
     */
    private static FogDefinition.Medium mean(ClientLevel level, BlockPos at,
        Function<FogDefinition, FogDefinition.Medium> setting, float blocks, boolean regardless) {
        if (!regardless && !addedBy(level, at, setting)) return null;

        return FogDefinition.Medium.mean(layered(level, at, setting).stream()
            .map(place -> place.inBlocks(blocks))
            .toList());
    }

    /** Whether the pushed fog or an add-on's fog at one of the biome layer's places states a setting. */
    private static boolean addedBy(ClientLevel level, BlockPos at, Function<FogDefinition, ?> setting) {
        FogDefinition pushed = ClientSession.current().fog();
        return pushed != null && setting.apply(pushed) != null || layer(at)
            .map(place -> AddonFogs.forBiome(level.getBiome(place).getRegisteredName()))
            .anyMatch(fog -> fog != null && setting.apply(fog) != null);
    }

    /**
     * The water fog the camera is in, in blocks and cleared through its `transition_fog`, or null while
     * the camera is in no water or no add-on's fog states a water block. The water block and the
     * `transition_fog` are each blended down the fog stack on their own ({@link #layered}), as the
     * Bedrock client 1.26.65.1 resolves the transition by a getter of its own: a place whose water block
     * states no transition takes one from a layer under it. A place whose fogs state no water block
     * takes the bottom's, which clears at once. The transition counts the real time the camera has been
     * under water. They shrink with the camera's depth ({@link #depthShare}). This is the target the
     * drawn water fog follows, which is held inside {@link #waterEndLimit} as it is drawn
     * ({@link FollowedFog}).
     */
    private static FogDefinition.Medium water(ClientLevel level, BlockPos at) {
        if (secondsUnder < 0 || !addedBy(level, at, FogDefinition::water)) return null;

        return FogDefinition.Medium.mean(cleared(level, at))
            .scaled(depthShare(wentUnderAt, PlatformRender.cameraPosition().y));
    }

    /** Each place's water block, in blocks and cleared through its `transition_fog`. */
    private static List<FogDefinition.Medium> cleared(ClientLevel level, BlockPos at) {
        float blocks = renderDistanceBlocks();
        float seconds = transitionSeconds();
        List<FogDefinition.Medium> waters = layered(level, at, FogDefinition::water);
        List<FogDefinition.Transition> transitions = layered(level, at, FogDefinition::transition);
        return IntStream.range(0, waters.size())
            .mapToObj(index -> {
                FogDefinition.Medium water = waters.get(index).inBlocks(blocks);
                FogDefinition.Transition transition = transitions.get(index);
                return transition == null ? water : transition.after(seconds, water, blocks);
            })
            .toList();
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
     * stack ({@link #layered}) in bytes, each place's mixed from its `transition_fog` start as the water
     * fog distances are. A place whose fogs state no water block takes the bottom's `#44AFF5`.
     */
    public static Vector3f waterColour(ClientLevel level, Camera camera) {
        return cleared(level, camera.blockPosition()).stream()
            .map(water -> new Vector3f(water.red(), water.green(), water.blue()))
            .collect(Vector3f::new, Vector3f::add, Vector3f::add)
            .div(LAYER.size());
    }

    /**
     * The volumetric air around the camera, blended down the fog stack ({@link #layered}) as Bedrock
     * blends its density, its coefficients and its asymmetry apart ({@link Volumetric.Volume#layered}).
     * A place's biome fog is an add-on's, else the one Mojang's own client biome names. The density
     * record is the air's mixed toward the weather's by the weather weight ({@link WeatherWeights}), as
     * the Bedrock client 1.26.65.1 mixes them in air.
     */
    public static Volumetric.Volume air(ClientLevel level, BlockPos camera) {
        Volumetric.Volume air = Volumetric.Volume.layered(
            layered(level, camera, fog -> stated(fog, "air", Volumetric::density)),
            layered(level, camera, fog -> stated(fog, "air", Volumetric::coefficients)),
            layered(level, camera, fog -> fog.volumetric() == null ? null : fog.volumetric().statedAsymmetry("air")),
            Volumetric.Volume.FALLBACK_AIR);
        Volumetric.Density weather = Volumetric.Density.layered(
            layered(level, camera, fog -> stated(fog, "weather", Volumetric::density)),
            Volumetric.Volume.FALLBACK_WEATHER);
        return air.withDensity(air.density().mix(weather, WeatherWeights.weight()));
    }

    /**
     * The Henyey-Greenstein asymmetry of a medium at the camera, blended down the fog stack
     * ({@link #layered}), a place where no layer states one taking `unstated`. A fog's water medium sets
     * this alone, whatever else it states.
     */
    public static float asymmetry(ClientLevel level, BlockPos camera, String medium, float unstated) {
        return (float) layered(level, camera,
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
     * fog stating it among the pushed fog, the place's biome fog ({@link #biomeFog}) and the bottom of
     * the stack, {@link FogDefinition#FALLBACK}, or null where none does. Bedrock's stack gives each
     * place a 27th of the biome layer and passes a share whose fog states nothing down to the layer under
     * it, so a mean of these over the places is its blend. The bottom states every distance, so a
     * distance is never null (FINDINGS-RE 117.1).
     */
    private static <T> List<T> layered(ClientLevel level, BlockPos camera, Function<FogDefinition, T> setting) {
        FogDefinition pushed = ClientSession.current().fog();
        return layer(camera)
            .map(place -> Stream.of(pushed, biomeFog(level.getBiome(place)), FogDefinition.FALLBACK)
                .filter(Objects::nonNull)
                .map(setting)
                .filter(Objects::nonNull)
                .findFirst()
                .orElse(null))
            .toList();
    }

    private static <T> T stated(FogDefinition fog, String medium, Function<Volumetric, Map<String, T>> part) {
        return fog.volumetric() == null ? null : part.apply(fog.volumetric()).get(medium);
    }

    /**
     * One volumetric medium (`air` or `water`) in a biome, or null where neither the pushed fog nor
     * that biome's fog states it. A pushed fog without that medium leaves the
     * biome's in force, as Bedrock's fog stack falls through a layer that does not state a setting.
     */
    public static Volumetric.Volume volumetric(Holder<Biome> biome, String medium) {
        FogDefinition top = ClientSession.current().fog();
        Volumetric.Volume pushed = top == null || top.volumetric() == null ? null : top.volumetric().volume(medium);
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


    /** The air the camera sees through ({@link #easedAir}) and the fog distances painted ({@link #painted}). */
    static void writeState(FloatBuffer state, StateRows.Tick tick) {
        Volumetric.Volume air = easedAir();
        if (air != null && air.dims()) {
            Volumetric.Density density = air.density();
            Vector3f albedo = air.coefficients().albedo();
            StateSlot.AIR_DENSITY.put(state, density.maxDensity(), density.zeroDensityHeight(),
                density.maxDensityHeight(), density.uniform() ? 1 : 0);
            StateSlot.AIR_ALBEDO.put(state, albedo.x, albedo.y, albedo.z);
            StateSlot.AIR_PHASE_G.put(state, air.henyeyGreensteinG());
            StateSlot.AIR_EXTINCTION.put(state, air.coefficients().extinction());
        }
        FogDefinition.Medium fog = painted();
        if (fog != null) StateSlot.PAINTED_FOG.put(state, fog.start(), fog.end());
    }
}
