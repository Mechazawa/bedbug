package at.ioexception.mcaddon.bedrock.behaviour;

import net.minecraft.SharedConstants;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.Identifier;
import net.minecraft.server.Bootstrap;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The tables that turn a Bedrock data value into what Java holds inside the stack. */
class ItemVariantTest {
    @BeforeAll
    static void bootstrap() {
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
    }

    @ParameterizedTest
    @CsvSource(delimiterString = "->", value = {
        "potion 0               -> minecraft:water",
        "potion 1               -> minecraft:mundane",
        "potion 5               -> minecraft:night_vision",
        "potion 8               -> minecraft:long_invisibility",
        "splash_potion 11       -> minecraft:strong_leaping",
        "lingering_potion 22    -> minecraft:strong_healing",
        "potion 42              -> minecraft:strong_slowness",
        "potion 43              -> minecraft:wind_charged",
        "potion 46              -> minecraft:infested",
        "arrow 1                -> minecraft:water",
        "arrow 6                -> minecraft:night_vision",
        "arrow 43               -> minecraft:strong_slowness",
        "arrow 47               -> minecraft:infested",
    })
    void namesThePotionABedrockValueStandsFor(String pair, String expected) {
        String[] stated = pair.strip().split(" ");
        assertEquals(expected.strip(), ItemVariant.tryFrom(stated[0], Integer.parseInt(stated[1])).potion());
    }

    @Test
    void everyPotionTheTableNamesIsOneJavaRegisters() {
        for (String id : ItemVariant.POTIONS) {
            if (id.isEmpty() || id.equals("decay")) continue;
            assertTrue(BuiltInRegistries.POTION.containsKey(Identifier.withDefaultNamespace(id)), id);
        }
    }

    @Test
    void everyStewEffectTheTableNamesIsOneJavaRegisters() {
        for (var effect : ItemVariant.STEW_EFFECTS) {
            assertTrue(BuiltInRegistries.MOB_EFFECT
                .containsKey(Identifier.withDefaultNamespace(effect.getKey())), effect.getKey());
        }
    }

    @Test
    void leavesAValueJavaHasNoPotionForUnanswered() {
        assertNull(ItemVariant.tryFrom("potion", 2));
        assertNull(ItemVariant.tryFrom("potion", 47));
        assertNull(ItemVariant.tryFrom("arrow", 0));
        assertNull(ItemVariant.tryFrom("arrow", 3));
        assertNull(ItemVariant.tryFrom("arrow", 48));
        assertNull(ItemVariant.tryFrom("tp:potion", 5));
    }

    @Test
    void buildsThePotionOfDecayAsFortySecondsOfWither() {
        ItemVariant decay = ItemVariant.tryFrom("potion", 36);

        assertNull(decay.potion());
        assertEquals("[{\"id\":\"minecraft:wither\",\"duration\":800,\"amplifier\":0}]",
            decay.components().getAsJsonObject("minecraft:potion_contents")
                .getAsJsonArray("custom_effects").toString());
    }

    @Test
    void writesAStewEffectInTicksAndAHornAsItsInstrument() {
        assertEquals("[minecraft:suspicious_stew_effects=[{\"id\":\"minecraft:blindness\",\"duration\":220}]]",
            ItemVariant.tryFrom("suspicious_stew", 3).suffix());
        assertEquals("[minecraft:instrument=\"minecraft:dream_goat_horn\"]",
            ItemVariant.tryFrom("goat_horn", 7).suffix());
        assertNull(ItemVariant.tryFrom("goat_horn", 8));
        assertNull(ItemVariant.tryFrom("suspicious_stew", 13));
    }

    @Test
    void anArrowWithAValueIsATippedArrowAndAnArrowWithNoneStaysPlain() {
        assertEquals("minecraft:tipped_arrow", ItemVariant.item("minecraft:arrow", 6));
        assertNull(ItemVariant.item("minecraft:arrow", 0));
        assertNull(ItemVariant.item("minecraft:arrow", 48));
        assertFalse(ItemVariant.keeps("minecraft:piston"));
    }
}
