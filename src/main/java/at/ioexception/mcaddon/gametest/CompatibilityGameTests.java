package at.ioexception.mcaddon.gametest;

import at.ioexception.mcaddon.convert.ConvertedPack;
import at.ioexception.mcaddon.registry.ActiveAddons;
import at.ioexception.mcaddon.report.Compatibility;
import at.ioexception.mcaddon.report.Verdict;
import at.ioexception.mcaddon.server.McAddonCommand;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;

import java.util.List;

/**
 * What `/mcaddon` tells a player and the console about how well each add-on works.
 *
 * `@GameTest` carries no attributes but `maxTicks`: before 26 it is Mojang's annotation.
 */
public final class CompatibilityGameTests {
    private static final String SECOND = "69ad336a-08f9-460e-96cb-04f5fc523976";

    /**
     * A player is given a line per add-on with its verdict and a link to its report, and the console
     * the whole text of the subcommand it typed.
     */
    @GameTest()
    public void aPlayerIsToldInALinePerAddOnAndTheConsoleIsToldEverything(GameTestHelper helper) {
        ConvertedPack test = addon(one -> "tp".equals(one.namespace()));
        if (test == null) {
            helper.succeed();
            return;
        }
        Compatibility report = Compatibility.of(test, ActiveAddons.active(), helper.getLevel().getServer());
        String expected = report.name() + ": " + report.verdict().brief().english() + " [Details]";

        List<Component> summary = McAddonCommand.summary(helper.getLevel().getServer());
        Component line = summary.stream().filter(one -> one.getString().equals(expected)).findFirst().orElse(null);
        helper.assertTrue(line != null, "No line reads \"" + expected + "\": " + summary.stream()
            .map(Component::getString).toList());
        helper.assertTrue(line.getSiblings().stream().anyMatch(part -> part.getStyle().getClickEvent() != null
                && part.getStyle().getClickEvent().toString().contains("/mcaddon report tp")),
            "The test pack's line does not link to /mcaddon report tp.");

        CommandSourceStack console = helper.getLevel().getServer().createCommandSourceStack();
        ServerPlayer player = helper.makeMockServerPlayerInLevel();
        List<String> typedByPlayer = BedrockCommandGameTests.typed(console.withEntity(player), "mcaddon entities");
        helper.assertTrue(typedByPlayer.contains(expected), "A player typing /mcaddon entities is not given the"
            + " summary: " + typedByPlayer);
        List<String> full = BedrockCommandGameTests.typed(console.withEntity(player), "mcaddon entities full");
        helper.assertTrue(full.contains("Test Add-On:") && full.size() > summary.size(),
            "/mcaddon entities full does not print the whole register: " + full);
        List<String> typedByConsole = BedrockCommandGameTests.typed(console, "mcaddon entities");
        helper.assertTrue(typedByConsole.contains("Test Add-On:") && !typedByConsole.contains(expected),
            "The console is not given the whole register: " + typedByConsole);

        List<String> opened = BedrockCommandGameTests.typed(console.withEntity(player), "mcaddon report tp");
        helper.assertTrue(!opened.isEmpty()
                && opened.get(0).equals(report.name() + ": " + report.verdict().sentence().english()),
            "A player whose client has no Bedbug is not given the report as text: " + opened);
        helper.succeed();
    }

    /** An error the second add-on's script throws makes that add-on "mostly works", and no other one. */
    @GameTest(maxTicks = 100)
    public void aScriptErrorDecidesTheVerdictOfTheAddOnWhoseScriptThrew(GameTestHelper helper) {
        ConvertedPack test = addon(one -> "tp".equals(one.namespace()));
        ConvertedPack second = addon(one -> one.packs().stream()
            .anyMatch(pack -> pack.manifest().uuid().toString().equals(SECOND)));
        if (test == null || second == null) {
            helper.succeed();
            return;
        }
        String thrown = "the second add-on throws on purpose";
        BedrockLines.run(helper, "scriptevent tq:throw now");
        helper.succeedWhen(() -> {
            Compatibility report = Compatibility.of(second, ActiveAddons.active(), helper.getLevel().getServer());
            helper.assertTrue(report.verdict().level() == Verdict.Level.MOSTLY,
                "The second add-on reads \"" + report.verdict().sentence().english() + "\" after its script threw.");
            helper.assertTrue(report.problems().stream().anyMatch(problem -> problem.english().contains(thrown)),
                "The second add-on's report does not name the error: " + report.problems());
            helper.assertTrue(Compatibility.of(test, ActiveAddons.active(), helper.getLevel().getServer())
                    .problems().stream()
                    .noneMatch(one -> one.english().contains(thrown)),
                "The second add-on's error is counted against the test pack.");
        });
    }

    private static ConvertedPack addon(java.util.function.Predicate<ConvertedPack> which) {
        return ActiveAddons.active().converted().stream().filter(which).findFirst().orElse(null);
    }
}
