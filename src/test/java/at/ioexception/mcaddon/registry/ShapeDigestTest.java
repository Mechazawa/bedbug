package at.ioexception.mcaddon.registry;

import at.ioexception.mcaddon.bedrock.behaviour.BlockDefinition;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonPrimitive;
import net.minecraft.SharedConstants;
import net.minecraft.server.Bootstrap;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import java.util.Arrays;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;

/**
 * The digest a server sends per archive and a client compares with its own reading. It has to come
 * out the same on two machines reading the same archive, so it may depend on nothing but what the
 * shapes sync.
 */
class ShapeDigestTest {
    private static final AddonRegistry.Shape LAMP =
        new AddonRegistry.Shape("block", "tp:lamp", "Test", "built", "[lit=[false, true]]");
    private static final AddonRegistry.Shape DUST = new AddonRegistry.Shape("item", "tp:dust", "Test", "{}", "{}");
    private static final AddonRegistry.Shape EMBER =
        new AddonRegistry.Shape("entity", "tp:ember", "Test", "creature 1.0 1.0", "creature 1.0 1.0");

    @BeforeAll
    static void bootstrap() {
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
    }

    @Test
    void isTheSameInEveryRunAndEveryOrder() {
        String expected = "89c2cffe08a5a8d3371006ef76e30f03ea2c83908a82a75bad1a6849d8351379";
        String digest = AddonRegistry.Shape.digest(List.of(LAMP, DUST, EMBER));
        assertEquals(digest, AddonRegistry.Shape.digest(List.of(EMBER, LAMP, DUST)));
        assertEquals(expected, digest);
    }

    @Test
    void followsTheBedrockValuesBehindABlocksStateIndices() {
        String digest = blockDigest("red", "blue");
        assertEquals(digest, blockDigest("red", "blue"));
        assertNotEquals(digest, blockDigest("blue", "red"));
        assertNotEquals(digest, blockDigest("red", "green"));
    }

    @Test
    void movesWithAStateAndNotWithWhatStaysOnOneSide() {
        String digest = AddonRegistry.Shape.digest(List.of(LAMP));
        assertNotEquals(digest, AddonRegistry.Shape.digest(List.of(
            new AddonRegistry.Shape("block", "tp:lamp", "Test", "built", "[lit=[false, true], level=[0, 1]]"))));
        assertEquals(digest, AddonRegistry.Shape.digest(List.of(
            new AddonRegistry.Shape("block", "tp:lamp", "Other name", "built otherwise", "[lit=[false, true]]"))));
    }

    private static String blockDigest(String... colours) {
        List<JsonElement> values = Arrays.stream(colours)
            .map(colour -> (JsonElement) new JsonPrimitive(colour)).toList();
        BlockDefinition definition = new BlockDefinition("tp:dye", Map.of(), null, false, new JsonObject(),
            Map.of("tp:colour", values), List.of(), new JsonObject(), new JsonObject(), Map.of());
        return AddonRegistry.Shape.digest(List.of(
            new AddonRegistry.Shape("block", "tp:dye", "Test", "built", AddonBlocks.synced(definition))));
    }
}
