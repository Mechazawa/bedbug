package at.ioexception.mcaddon.clientgametest;

import java.util.List;
import java.util.Set;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.loader.api.ModContainer;
import net.fabricmc.loader.api.entrypoint.EntrypointContainer;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * A client game test class this client runs, which logs a line as it starts.
 *
 * The build splits the classes between several clients and names this client's share by simple
 * class name in `mcaddon.clientTests`. With no such property every class runs. The start lines
 * are what the build reads back to name the test a failed client was running.
 */
public record TestShard(EntrypointContainer<FabricClientGameTest> test)
    implements EntrypointContainer<FabricClientGameTest> {
    private static final Logger LOGGER = LoggerFactory.getLogger("Client game test shard");

    public static List<EntrypointContainer<FabricClientGameTest>> keep(
        List<EntrypointContainer<FabricClientGameTest>> all) {
        String named = System.getProperty("mcaddon.clientTests");
        Set<String> share = named == null ? null : Set.of(named.split(","));
        List<EntrypointContainer<FabricClientGameTest>> kept = all.stream()
            .map(TestShard::new)
            .filter(shard -> share == null || share.contains(shard.simpleName()))
            .<EntrypointContainer<FabricClientGameTest>>map(shard -> shard)
            .toList();
        LOGGER.info("This client runs {} of the {} client game test classes", kept.size(), all.size());
        return kept;
    }

    @Override
    public FabricClientGameTest getEntrypoint() {
        FabricClientGameTest delegate = test.getEntrypoint();
        return context -> {
            LOGGER.info("Client game test started: {}", simpleName());
            delegate.runTest(context);
        };
    }

    @Override
    public ModContainer getProvider() {
        return test.getProvider();
    }

    @Override
    public String getDefinition() {
        return test.getDefinition();
    }

    private String simpleName() {
        return getDefinition().substring(getDefinition().lastIndexOf('.') + 1);
    }
}
