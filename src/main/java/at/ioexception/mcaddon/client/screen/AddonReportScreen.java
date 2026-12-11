package at.ioexception.mcaddon.client.screen;

import at.ioexception.mcaddon.report.Compatibility;
import at.ioexception.mcaddon.report.Verdict;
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
    private boolean details;

    AddonReportScreen(Screen parent, AddonEntry addon) {
        this(parent, Compatibility.of(addon.converted()));
    }

    public AddonReportScreen(Screen parent, Compatibility report) {
        super(Component.translatable("mcaddon.report.title", report.name()), parent);
        this.report = report;
    }

    public Compatibility report() {
        return report;
    }

    @Override
    protected void fill() {
        List<Card.Line> lines = new ArrayList<>();
        lines.add(new Card.Line(Component.literal(report.verdict().sentence()), report.verdict().level().colour()));
        String contents = report.contents().sentence();
        if (!contents.isEmpty()) lines.add(new Card.Line(Component.literal(contents), Card.GREY));
        report.problems().forEach(problem -> lines.add(new Card.Line(Component.literal(problem), PROBLEM)));
        card(null, lines, report.verdict().level() == Verdict.Level.BROKEN, List.of());

        Map<String, List<Compatibility.Notice>> groups = report.notices().stream()
            .collect(Collectors.groupingBy(Compatibility.Notice::group, LinkedHashMap::new, Collectors.toList()));
        groups.forEach((group, notices) -> {
            heading(group);
            notices.forEach(notice -> bullet(notice.text(), Card.WHITE));
            gap();
        });
        if (report.details().isEmpty()) return;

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
