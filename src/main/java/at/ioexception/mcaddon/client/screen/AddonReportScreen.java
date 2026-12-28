package at.ioexception.mcaddon.client.screen;

import at.ioexception.mcaddon.report.Compatibility;
import at.ioexception.mcaddon.report.NoteKind;
import at.ioexception.mcaddon.report.Verdict;
import at.ioexception.mcaddon.util.LangText;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

/**
 * How well one add-on works: a card with the verdict, what the add-on adds and what decided the
 * verdict, then what is ignored under a heading per group, and the raw lines behind a Details button.
 *
 * Opened from the add-on list it reads this process, and opened from a server's `/mcaddon report` it
 * shows the report the server sent, which knows how the add-on's script ran there.
 */
public final class AddonReportScreen extends ColumnScreen {
    private static final int PROBLEM = 0xFFFF7777;
    private static final int DETAILS_WIDTH = 120;

    private final Compatibility report;
    /** Whether the add-on's script runs on a server this client does not host, which tells it nothing of it. */
    private final boolean scriptOnServer;
    private boolean details;

    AddonReportScreen(Screen parent, AddonEntry addon) {
        this(parent, addon.report(), addon.active() && onServer());
    }

    public AddonReportScreen(Screen parent, Compatibility report) {
        this(parent, report, false);
    }

    private AddonReportScreen(Screen parent, Compatibility report, boolean onServer) {
        super(Component.translatable("mcaddon.report.title", report.name()), parent);
        this.report = report;
        this.scriptOnServer = onServer && report.contents().script();
    }

    private static boolean onServer() {
        Minecraft client = Minecraft.getInstance();
        return client.getConnection() != null && !client.hasSingleplayerServer();
    }

    public Compatibility report() {
        return report;
    }

    @Override
    protected void fill() {
        List<Card.Line> lines = new ArrayList<>();
        lines.add(new Card.Line(report.verdict().sentence().component(), report.verdict().level().colour()));
        LangText contents = report.contents().sentence();
        if (contents != null) lines.add(new Card.Line(contents.component(), Card.GREY));
        report.problems().forEach(problem -> lines.add(new Card.Line(problem.component(), PROBLEM)));
        if (scriptOnServer) {
            lines.add(new Card.Line(Component.translatable("mcaddon.report.script_on_server"), Card.GREY));
        }
        card(null, lines, report.verdict().level() == Verdict.Level.BROKEN, List.of());

        Map<NoteKind.Group, List<Compatibility.Notice>> groups = report.notices().stream()
            .collect(Collectors.groupingBy(Compatibility.Notice::group, LinkedHashMap::new, Collectors.toList()));
        groups.forEach((group, notices) -> {
            heading(group.title().component().getString());
            notices.forEach(notice -> bullet(notice.text().component().getString(), Card.WHITE));
        });
        if (report.details().isEmpty()) return;

        gap();
        widget(Button.builder(Component.translatable(details ? "mcaddon.report.details.hide"
                : "mcaddon.report.details.show"), button -> {
                    details = !details;
                    rebuildWidgets();
                })
            .bounds(left(), 0, DETAILS_WIDTH, BUTTON_HEIGHT)
            .build());
        nextRow();
        if (details) report.details().forEach(line -> text(line, Card.GREY));
    }
}
