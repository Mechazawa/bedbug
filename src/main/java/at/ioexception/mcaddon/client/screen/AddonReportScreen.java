package at.ioexception.mcaddon.client.screen;

import at.ioexception.mcaddon.pack.BedrockPack;
import at.ioexception.mcaddon.pack.GapReport;
import at.ioexception.mcaddon.pack.PackSet;
import at.ioexception.mcaddon.script.ScriptHost;
import at.ioexception.mcaddon.server.ServerHooks;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;

import java.util.ArrayList;
import java.util.List;

/**
 * What loaded of one add-on and what this mod could not do for it, the same lines `/mcaddon packs`,
 * `/mcaddon entities` and `/mcaddon scripts` print for it.
 *
 * A gap no one add-on can be held to, such as a line typed after `/bedrock`, is listed under a
 * heading of its own, since it may have come from any of them. Scripts run on the server, so a
 * client playing on another machine reports none running, and `/mcaddon scripts` asks the server.
 */
public final class AddonReportScreen extends ColumnScreen {
    private final AddonEntry addon;

    AddonReportScreen(Screen parent, AddonEntry addon) {
        super(Component.translatable("mcaddon.report.title", addon.converted().displayName()), parent);
        this.addon = addon;
    }

    @Override
    protected void fill() {
        List<BedrockPack> packs = addon.converted().packs();
        packs.stream().map(PackSet::report).forEach(lines -> lines.forEach(this::text));
        gap();

        ScriptHost scripts = ServerHooks.scripts();
        List<String> own = new ArrayList<>(addon.converted().gaps().lines());
        List<String> shared = new ArrayList<>(GapReport.SHARED.lines());
        if (scripts != null) {
            packs.stream().map(scripts.coverage()::report).forEach(own::addAll);
            shared.addAll(scripts.coverage().unattributed());
        }
        if (own.isEmpty()) own.add(Component.translatable("mcaddon.report.none").getString());
        own.forEach(this::text);
        if (shared.isEmpty()) return;

        gap();
        text(Component.translatable("mcaddon.report.shared").getString());
        shared.forEach(this::text);
    }
}
