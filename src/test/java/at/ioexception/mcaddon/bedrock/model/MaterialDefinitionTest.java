package at.ioexception.mcaddon.bedrock.model;

import at.ioexception.mcaddon.pack.BedrockPack;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * How a Bedrock material answers the questions a Java render type is chosen by.
 *
 * A material says what it wants two ways: through its own defines and states, and through the name
 * of the material it is written on top of. Culling is the one that inverts: the entity materials
 * ship with culling already off, so a pack asks for culling by removing a state rather than by
 * adding one, and an absent state therefore cannot mean the same thing as a removed one.
 *
 * Both removal lists point at the parent. What a material removes is almost always something the
 * material above it added, so a removal has to survive until the chain is folded together instead of
 * being applied where it is written.
 */
class MaterialDefinitionTest {
    @TempDir
    Path directory;

    @ParameterizedTest
    @CsvSource({
        "entity_alphablend, '', true",
        "entity_blend, '', true",
        "entity, Blending, true",
        "entity_alphatest, '', false",
        "entity, DisableCulling, false",
    })
    void blendsOnItsOwnStateOrOnTheParentsName(String parent, String states, boolean expected) {
        assertEquals(expected, material(parent, "", states, "").blends());
    }

    @ParameterizedTest
    @CsvSource({
        "entity, USE_EMISSIVE, true",
        "entity, USE_ONLY_EMISSIVE, true",
        "entity_emissive_alpha, '', true",
        "entity, USE_OVERLAY, false",
        "entity, '', false",
    })
    void glowsOnItsOwnDefineOrOnTheParentsName(String parent, String defines, boolean expected) {
        assertEquals(expected, material(parent, defines, "", "").emissive());
    }

    @ParameterizedTest
    @CsvSource({
        "'', '', false",
        "DisableCulling, '', false",
        "'', DisableCulling, true",
    })
    void cullsOnlyWhenDisableCullingWasRemoved(String states, String removed, boolean expected) {
        assertEquals(expected, material("entity", "", states, removed).culls());
    }

    @Test
    void isInvisibleWhenThePassWritesNoColour() {
        assertTrue(material("entity", "", "DisableColorWrite", "").masksDepth());
        assertFalse(material("entity", "", "Blending", "").masksDepth());
    }

    @Test
    void dissolvesLikeTheGamesDragonByItsOwnFieldsOrByTheGamesNames() throws IOException {
        Map<String, MaterialDefinition> materials = readMaterials("""
            {
              "materials": {
                "mask:entity": {"+defines": ["TINTED_ALPHA_TEST"], "+states": ["DisableColorWrite"]},
                "drawn:entity": {"depthFunc": "Equal", "+defines": ["ALPHA_TEST"]},
                "child:drawn": {}
              }
            }
            """);

        assertTrue(materials.get("mask").masksDepth());
        assertEquals(0.8f, materials.get("mask").keptAlpha(0.625f), 1e-6);
        assertTrue(materials.get("child").testsEqualDepth());
        assertFalse(materials.get("mask").testsEqualDepth());

        assertTrue(MaterialDefinition.ofGame("entity_dissolve_layer0.skinning").masksDepth());
        assertEquals(0.25f, MaterialDefinition.ofGame("entity_dissolve_layer0").keptAlpha(2f), 1e-6);
        assertTrue(MaterialDefinition.ofGame("entity_dissolve_layer1.skinning").testsEqualDepth());
        assertEquals(0.5f, material("entity_alphatest", "", "DisableColorWrite", "").keptAlpha(1f), 1e-6);
        assertEquals(0f, material("entity", "", "DisableColorWrite", "").keptAlpha(1f), 1e-6);
    }

    @ParameterizedTest
    @CsvSource({
        "entity, 'MASKED_MULTITEXTURE ALPHA_TEST', '', true, true",
        "villager_v2_masked, '', '', true, true",
        "entity_multitexture_masked, '', 'ALPHA_TEST', true, false",
        "villager_v2_masked, '', 'MASKED_MULTITEXTURE', false, true",
        "entity_alphatest, '', '', false, true",
        "wandering_trader, '', '', false, true",
        "wandering_trader, '', 'ALPHA_TEST', false, false",
        "entity, '', '', false, false",
    })
    void masksTheSecondTextureOnItsDefineOrOnTheGamesMaskedMaterials(String parent, String defines,
        String removedDefines, boolean masks, boolean tests) {
        MaterialDefinition material = new MaterialDefinition("test", parent, words(defines), Set.of(), Set.of(),
            words(removedDefines));
        assertEquals(masks, material.masksSecondTexture());
        assertEquals(tests, material.dropsFaintTexels());
    }

    @ParameterizedTest
    @CsvSource({
        "entity, 'MULTI_COLOR_TINT ALPHA_TEST', '', true",
        "entity_alphatest_multicolor_tint, '', '', true",
        "entity_alphatest_multicolor_tint, '', 'MULTI_COLOR_TINT', false",
        "entity_alphatest_change_color, '', '', false",
    })
    void tintsByChannelOnItsDefineOrOnTheGamesMaterial(String parent, String defines, String removedDefines,
        boolean tints) {
        MaterialDefinition material = new MaterialDefinition("test", parent, words(defines), Set.of(), Set.of(),
            words(removedDefines));
        assertEquals(tints, material.tintsByChannel());
        assertFalse(material.readsControllerColour() && tints);
    }

    @ParameterizedTest
    @CsvSource({
        "entity_multitexture, COLOR_SECOND_TEXTURE, '', true, false",
        "entity_multitexture_color_mask, '', '', true, false",
        "horse_leather_armor, '', '', true, true",
        "entity_multitexture_alpha_test_color_mask, '', 'ALPHA_TEST', true, false",
        "horse_leather_armor, '', 'COLOR_SECOND_TEXTURE', false, true",
    })
    void tintsTheThirdTextureOnItsDefineOrOnTheGamesMaterials(String parent, String defines,
        String removedDefines, boolean tints, boolean tests) {
        MaterialDefinition material = new MaterialDefinition("test", parent, words(defines), Set.of(), Set.of(),
            words(removedDefines));
        assertEquals(tints, material.tintsThirdTexture());
        assertEquals(tests, material.dropsFaintTexels());
    }

    /** A child inherits its parent's defines and states, and its own removals win over both. */
    @Test
    void foldsAParentIntoTheChild() throws IOException {
        Map<String, MaterialDefinition> materials = readMaterials("""
            {
              "materials": {
                "base": {"+defines": ["USE_EMISSIVE"], "+states": ["DisableCulling", "Blending"]},
                "child:base": {"-states": ["DisableCulling"]}
              }
            }
            """);

        MaterialDefinition child = materials.get("child");
        assertTrue(child.emissive());
        assertTrue(child.blends());
        assertTrue(child.culls());
        assertFalse(materials.get("base").culls());
    }

    /** Resolution walks the whole chain, so a grandparent's defines reach the child as well. */
    @Test
    void foldsAWholeChainAndNotOnlyTheDirectParent() throws IOException {
        Map<String, MaterialDefinition> materials = readMaterials("""
            {
              "materials": {
                "base": {"+defines": ["USE_EMISSIVE"]},
                "middle:base": {"+states": ["Blending"]},
                "child:middle": {"+states": ["DisableColorWrite"]}
              }
            }
            """);

        MaterialDefinition child = materials.get("child");
        assertTrue(child.emissive());
        assertTrue(child.blends());
        assertTrue(child.masksDepth());
        assertFalse(materials.get("middle").masksDepth());
    }

    /**
     * `-defines` cancels a define the parent added, which is the only thing a pack writes it for.
     *
     * Applying it where it is written would leave it with nothing to remove: a material's own
     * `+defines` are the ones it chose to have, so cancelling them in the same object is a no-op.
     */
    @Test
    void dropsADefineTheParentAdded() throws IOException {
        Map<String, MaterialDefinition> materials = readMaterials("""
            {
              "materials": {
                "base": {"+defines": ["USE_EMISSIVE"]},
                "child:base": {"-defines": ["USE_EMISSIVE"]}
              }
            }
            """);

        assertTrue(materials.get("base").emissive());
        assertFalse(materials.get("child").emissive());
    }

    @Test
    void dropsADefineItsGrandparentAdded() throws IOException {
        Map<String, MaterialDefinition> materials = readMaterials("""
            {
              "materials": {
                "base": {"+defines": ["USE_EMISSIVE"]},
                "middle:base": {"+states": ["Blending"]},
                "child:middle": {"-defines": ["USE_EMISSIVE"]}
              }
            }
            """);

        assertTrue(materials.get("middle").emissive());
        assertFalse(materials.get("child").emissive());
        assertTrue(materials.get("child").blends());
    }

    /** A removal reaches as far down the chain as the define did, and no further. */
    @Test
    void letsALaterMaterialAddBackADefineItsParentDropped() throws IOException {
        Map<String, MaterialDefinition> materials = readMaterials("""
            {
              "materials": {
                "base": {"+defines": ["USE_EMISSIVE"]},
                "middle:base": {"-defines": ["USE_EMISSIVE"]},
                "child:middle": {"+defines": ["USE_EMISSIVE"]}
              }
            }
            """);

        assertFalse(materials.get("middle").emissive());
        assertTrue(materials.get("child").emissive());
    }

    @Test
    void dropsADefineItAddedItself() throws IOException {
        Map<String, MaterialDefinition> materials = readMaterials("""
            {
              "materials": {
                "solo": {"+defines": ["USE_EMISSIVE", "USE_OVERLAY"], "-defines": ["USE_EMISSIVE"]}
              }
            }
            """);

        assertFalse(materials.get("solo").emissive());
    }

    private Map<String, MaterialDefinition> readMaterials(String body) throws IOException {
        Path pack = directory.resolve("pack");
        Files.createDirectories(pack.resolve("materials"));
        Files.writeString(pack.resolve("materials").resolve("entity.material"), body);
        return MaterialDefinition.readAll(new BedrockPack(pack, null, "test.mcaddon"));
    }

    private static MaterialDefinition material(String parent, String defines, String states, String removed) {
        return new MaterialDefinition("test", parent, words(defines), words(states), words(removed), Set.of());
    }

    private static Set<String> words(String value) {
        return value.isBlank() ? Set.of() : Set.of(value.split(" "));
    }
}
