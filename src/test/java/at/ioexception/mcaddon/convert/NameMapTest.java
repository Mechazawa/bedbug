package at.ioexception.mcaddon.convert;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

class NameMapTest {
    @Test
    void renamesTheEffectsTheEditionsSpellApart() {
        assertEquals("minecraft:hero_of_the_village", NameMap.EFFECTS.java("village_hero"));
        assertEquals("minecraft:hero_of_the_village", NameMap.EFFECTS.java("minecraft:village_hero"));
        assertEquals("minecraft:village_hero", NameMap.EFFECTS.bedrock("minecraft:hero_of_the_village"));
        assertEquals("minecraft:speed", NameMap.EFFECTS.java("speed"));
    }

    @Test
    void leavesAnAddOnsEffectUnderItsOwnName() {
        assertEquals("othermod:fatal_poison", NameMap.EFFECTS.java("othermod:fatal_poison"));
        assertEquals("othermod:hero_of_the_village", NameMap.EFFECTS.bedrock("othermod:hero_of_the_village"));
    }

    @Test
    void renamesABiomeWrittenWithOrWithoutItsNamespace() {
        assertEquals("minecraft:ice_spikes", NameMap.BIOMES.java("ice_plains_spikes"));
        assertEquals("minecraft:ice_spikes", NameMap.BIOMES.java("minecraft:ice_plains_spikes"));
        assertEquals("tp:glade", NameMap.BIOMES.java("tp:glade"));
    }
}
