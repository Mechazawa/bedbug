package at.ioexception.mcaddon.client.render;

import at.ioexception.mcaddon.bedrock.fog.FogDefinition;
import at.ioexception.mcaddon.bedrock.fog.Volumetric;
import at.ioexception.mcaddon.registry.AddonFogs;
import net.minecraft.client.Camera;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.world.attribute.EnvironmentAttributes;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.material.FogType;
import org.joml.Vector3f;

import java.util.List;
import java.util.Optional;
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
    private static final int WATER_BLEND_PLACES = 9;
    private static final int WATER_BLEND_SPACING = 16;

    private static FogDefinition active;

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
     * The fog block the frame should be painted with, or null to keep what the game computed.
     *
     * The pushed fog wins over the camera biome's. Lava and powder snow replace the whole frame's
     * fog. A fog stating no weather block, and a biome with no fog of its own, take the weather block of
     * `minecraft:fog_default`, as Bedrock's fog stack falls through a layer that leaves a setting out
     * (read from the Bedrock client 1.26.65.1, whose ice plains fog states only water). Weather is mixed
     * over the air fog by `weather`: while the Bedbug Vibrant pack draws Bedrock's fog
     * weight (`WeatherWeights.fog`), else how hard it rains at the camera. The biome's air and
     * water fog travel as environment attributes, which carry the colour blended across biomes and
     * distances only in blocks, so a biome's air distance written as a multiple of the render
     * distance is resolved here and drawn with the colour the game computed.
     *
     * @param drawn the fog the game already computed for this frame, in blocks
     */
    public static FogDefinition.Medium paint(FogType medium, ClientLevel level, BlockPos at,
        boolean fireResistant, float weather, FogDefinition.Medium drawn) {
        if (medium != FogType.WATER) {
            underWaterSince = -1;
        } else if (underWaterSince < 0) {
            underWaterSince = level.getGameTime();
        }

        FogDefinition fog = active != null ? active
            : AddonFogs.forBiome(level.getBiome(at).getRegisteredName());
        FogDefinition whole = AddonFogs.all().get(WHOLE_WORLD);
        FogDefinition.Medium statedWeather = fog != null && fog.weather() != null ? fog.weather()
            : whole == null ? null : whole.weather();
        if (fog == null && (medium != FogType.NONE || statedWeather == null)) return null;

        float blocks = renderDistanceBlocks();
        if (medium == FogType.LAVA) return inBlocks(fog.lava(fireResistant), blocks);
        if (medium == FogType.POWDER_SNOW) return inBlocks(fog.powderSnow(), blocks);
        if (medium == FogType.WATER) return underWater(fog, drawn, blocks, level.getGameTime());
        if (medium != FogType.NONE) return null;

        FogDefinition.Medium air = fog == null ? null : openAir(fog.air(), drawn, blocks);
        FogDefinition.Medium weatherFog = inBlocks(statedWeather, blocks);
        boolean falling = weatherFog != null && level.precipitationAt(at) != Biome.Precipitation.NONE
            && level.canSeeSky(at);
        return falling ? (air == null ? drawn : air).mix(weatherFog, weather) : air;
    }

    /**
     * The water fog the camera is in, in blocks and cleared through its `transition_fog`, or null while
     * the camera is in no water or no fog states a water block. The pushed fog's water block wins;
     * else each of the nine places Bedrock blends the water fog over ({@link #waterBlendPlaces}) takes
     * its biome's, falling through to `minecraft:fog_default`'s, and the distances are their mean, as
     * Bedrock blends them (read from the Bedrock client 1.26.65.1, whose water fog end moved from the
     * beach's to the swamp's across their border). Bedrock fogs everything under water by these
     * distances (see VibrantPack).
     */
    public static FogDefinition.Medium water(ClientLevel level, BlockPos at) {
        if (underWaterSince < 0) return null;

        float blocks = renderDistanceBlocks();
        float seconds = (level.getGameTime() - underWaterSince) / (float) TICKS_PER_SECOND;
        if (active != null && active.water() != null) return cleared(active, blocks, seconds);

        List<FogDefinition.Medium> places = waterBlendPlaces(at)
            .map(place -> Stream.of(AddonFogs.forBiome(level.getBiome(place).getRegisteredName()),
                    AddonFogs.all().get(WHOLE_WORLD))
                .filter(fog -> fog != null && fog.water() != null)
                .findFirst()
                .map(fog -> cleared(fog, blocks, seconds)))
            .flatMap(Optional::stream)
            .toList();
        return places.isEmpty() ? null : FogDefinition.Medium.mean(places);
    }

    /**
     * The water `fog_color` of the fog in force at the camera, its bytes over 255. The pushed fog's
     * water block wins. Else Bedrock mixes the colours of nine places around the eye in bytes, read
     * from the Bedrock client 1.26.65.1: across a border between two biomes the colour was a mix of
     * their two in whole ninths. Each place ({@link #waterBlendPlaces}) takes its biome's fog (an
     * add-on's, else the one Mojang's own client biome names), else `minecraft:fog_default`'s (an
     * add-on's, else Mojang's), each layer that states no water block falling through to the next, as
     * Bedrock's fog stack does, and where no layer states one, the water fog colour Java gives that
     * biome.
     */
    public static Vector3f waterColour(ClientLevel level, Camera camera) {
        if (active != null && active.water() != null) return colourOf(active.water());

        BiomeFogs mojangs = VibrantSettings.active().fogs();
        return waterBlendPlaces(camera.blockPosition())
            .map(place -> {
                Holder<Biome> biome = level.getBiome(place);
                String name = biome.getRegisteredName();
                return Stream.of(AddonFogs.forBiome(name), mojangs.of(name), AddonFogs.all().get(WHOLE_WORLD),
                        mojangs.wholeWorld())
                    .filter(fog -> fog != null && fog.water() != null)
                    .findFirst()
                    .map(fog -> colourOf(fog.water()))
                    .orElseGet(() -> {
                        int java = biome.value().getAttributes().applyModifier(EnvironmentAttributes.WATER_FOG_COLOR,
                            EnvironmentAttributes.WATER_FOG_COLOR.defaultValue());
                        return new Vector3f(java >> 16 & 0xFF, java >> 8 & 0xFF, java & 0xFF).div(255);
                    });
            })
            .collect(Vector3f::new, Vector3f::add, Vector3f::add)
            .div(WATER_BLEND_PLACES);
    }

    /**
     * The places whose water fog Bedrock blends at the eye. Bedrock mixes nine, and carries a blend
     * spacing of 16 blocks beside them, but how they lie was not read; here they are a 3 by 3 grid 16
     * blocks apart at the eye's height, centred on the eye's block.
     */
    private static Stream<BlockPos> waterBlendPlaces(BlockPos eye) {
        return IntStream.range(0, WATER_BLEND_PLACES)
            .mapToObj(index -> eye.offset((index % 3 - 1) * WATER_BLEND_SPACING, 0,
                (index / 3 - 1) * WATER_BLEND_SPACING));
    }

    private static FogDefinition.Medium cleared(FogDefinition fog, float blocks, float seconds) {
        FogDefinition.Medium water = fog.water().inBlocks(blocks);
        return fog.transition() == null ? water : fog.transition().after(seconds, water, blocks);
    }

    private static Vector3f colourOf(FogDefinition.Medium medium) {
        return new Vector3f(medium.red(), medium.green(), medium.blue());
    }

    /**
     * The water block, drawn at once or cleared toward from its `transition_fog`.
     *
     * Java clears the water fog with its own timer, so a pack's water block is always drawn here,
     * with the colour the biome's attributes blended unless it was pushed.
     */
    private static FogDefinition.Medium underWater(FogDefinition fog, FogDefinition.Medium drawn,
        float blocks, long now) {
        if (fog.water() == null) return null;

        FogDefinition.Medium water = fog.water().inBlocks(blocks);
        if (active == null) water = drawn.reaching(water);
        return fog.transition() == null ? water
            : fog.transition().after((now - underWaterSince) / (float) TICKS_PER_SECOND, water, blocks);
    }

    /**
     * The Henyey-Greenstein asymmetry of a medium in a biome: the pushed fog's, else the biome fog's,
     * else `unstated`. A fog's water medium sets this alone, whatever else it states.
     */
    public static float asymmetry(Holder<Biome> biome, String medium, float unstated) {
        Float pushed = active == null || active.volumetric() == null ? null
            : active.volumetric().statedAsymmetry(medium);
        if (pushed != null) return pushed;

        FogDefinition own = biomeFog(biome);
        Float stated = own == null || own.volumetric() == null ? null : own.volumetric().statedAsymmetry(medium);
        return stated == null ? unstated : stated;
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

    /**
     * A pushed fog's block whole, or the part of a biome's block its attributes cannot carry.
     * Null where the game's own numbers already are the block.
     */
    private static FogDefinition.Medium openAir(FogDefinition.Medium stated, FogDefinition.Medium drawn,
        float blocks) {
        if (stated == null) return null;
        if (active != null) return stated.inBlocks(blocks);

        return stated.scaledToRenderDistance() ? drawn.reaching(stated.inBlocks(blocks)) : null;
    }

    private static FogDefinition.Medium inBlocks(FogDefinition.Medium medium, float blocks) {
        return medium == null ? null : medium.inBlocks(blocks);
    }

    public static float renderDistanceBlocks() {
        return Minecraft.getInstance().options.getEffectiveRenderDistance() * (float) BLOCKS_PER_CHUNK;
    }
}
