package at.ioexception.mcaddon.resource;

import org.junit.jupiter.api.Test;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.function.Predicate;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

/**
 * Every texture set the committed list names is written under a Java block texture this version of the
 * game ships, or declared Bedrock's own with a reason.
 */
class BlockMaterialsListTest {
    private static final String BEDROCK_ONLY = "/mcaddon/block_materials_bedrock_only.tsv";

    /**
     * The list pairs sets with 26.2's textures, and an older version lacks the blocks Java added and the
     * textures it renamed since, which the conversion passes over.
     */
    //? if >=26.2 {
    private static final boolean SHIPS_LISTED_TEXTURES = true;
    //?} else {
    /*private static final boolean SHIPS_LISTED_TEXTURES = false;
    *///?}

    /** The declared sets, by path, to their reason. */
    private static Map<String, String> bedrockOnly() throws IOException {
        try (InputStream stream = BlockMaterialsListTest.class.getResourceAsStream(BEDROCK_ONLY)) {
            if (stream == null) throw new IOException("missing " + BEDROCK_ONLY);
            return new BufferedReader(new InputStreamReader(stream, StandardCharsets.UTF_8)).lines()
                .filter(line -> !line.isBlank() && !line.startsWith("#"))
                .map(line -> line.split("\t"))
                .collect(Collectors.toMap(fields -> fields[1], fields -> fields[0]));
        }
    }

    private static boolean javaHas(String name) {
        return BlockMaterialsListTest.class.getResource("/assets/minecraft/textures/block/" + name + ".png") != null;
    }

    private static boolean javaHasParticle(String name) {
        return BlockMaterialsListTest.class.getResource("/assets/minecraft/textures/particle/" + name + ".png") != null;
    }

    /** What is wrong with a list against the declared sets and the textures Java ships, one line each. */
    private static List<String> problems(BlockMaterials materials, Map<String, String> declared,
        Predicate<String> javaHas) {
        return Stream.of(
            materials.javaNames().entrySet().stream().filter(pair -> !javaHas.test(pair.getValue()))
                .map(pair -> pair.getKey() + " names " + pair.getValue() + ", which Java does not ship"),
            materials.javaNames().keySet().stream().filter(declared::containsKey)
                .map(path -> path + " is declared Bedrock's own and names a Java texture"),
            materials.bedrockOwn().stream().filter(path -> !declared.containsKey(path))
                .map(path -> path + " names no Java texture and is not declared Bedrock's own"))
            .flatMap(Function.identity()).toList();
    }

    @Test
    void everySetNamesAJavaTextureOrIsDeclaredBedrocksOwn() throws IOException {
        assumeTrue(SHIPS_LISTED_TEXTURES, "the list names 26.2's textures");
        BlockMaterials listed = BlockMaterials.listed();

        assertTrue(listed.commit().matches("[0-9a-f]{40}"), listed.commit());
        assertTrue(listed.archiveBytes() > 0);
        assertFalse(listed.javaNames().isEmpty());
        assertEquals(List.of(), problems(listed, bedrockOnly(), BlockMaterialsListTest::javaHas));
    }

    @Test
    void everyParticleRegionNamesAJavaParticleTexture() {
        assumeTrue(SHIPS_LISTED_TEXTURES, "the list names 26.2's particle textures");
        List<BlockMaterials.ParticleRegion> particles = BlockMaterials.listed().particles();

        assertFalse(particles.isEmpty());
        assertEquals(List.of(), particles.stream().filter(region -> !javaHasParticle(region.javaName()))
            .map(BlockMaterials.ParticleRegion::javaName).toList());
    }

    @Test
    void everyDeclaredSetIsOneTheListHolds() throws IOException {
        List<String> own = BlockMaterials.listed().bedrockOwn();

        assertEquals(List.of(), bedrockOnly().keySet().stream().filter(path -> !own.contains(path)).sorted().toList());
    }

    @Test
    void aSetNamingATextureJavaLacksIsAProblem() {
        BlockMaterials materials = BlockMaterials.read(List.of("commit\tabc123",
            "set\tresource_pack/textures/blocks/rock\tno_such_texture",
            "set\tresource_pack/textures/blocks/glow\t->"));

        assertEquals(2, problems(materials, Map.of(), BlockMaterialsListTest::javaHas).size());
        assertEquals(1, problems(materials, Map.of("resource_pack/textures/blocks/glow", "variant"),
            BlockMaterialsListTest::javaHas).size());
    }
}
