package at.ioexception.mcaddon.client.screen;

import at.ioexception.mcaddon.report.Compatibility;
import at.ioexception.mcaddon.report.NoteKind;
import at.ioexception.mcaddon.report.Verdict;
import at.ioexception.mcaddon.util.LangText;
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
 * verdict, then the differences from Bedrock under a heading per group, and the raw lines behind a
 * Details button. Showing the details scrolls the column so that the button and the lines under it
 * stand at its top, since they open below the part in view.
 *
 * Opened from the add-on list it reads this process, and opened from a server's `/mcaddon report` it
 * shows the report the server sent, which knows how the add-on's script ran there.
 */
public final class AddonReportScreen extends ColumnScreen {
    private static final int PROBLEM = 0xFFFF7777;

    private final Compatibility report;
    private boolean details;

    AddonReportScreen(Screen parent, AddonEntry addon) {
        this(parent, Compatibility.of(addon.converted(),
            net.minecraft.client.Minecraft.getInstance().getSingleplayerServer()));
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
        lines.add(new Card.Line(report.verdict().sentence().component(), report.verdict().level().colour()));
        LangText differences = report.verdict().differencesSentence();
        if (differences != null) lines.add(new Card.Line(differences.component(), Card.GREY));
        LangText contents = report.contents().sentence();
        if (contents != null) lines.add(new Card.Line(contents.component(), Card.GREY));
        report.problems().forEach(problem -> lines.add(new Card.Line(problem.component(), PROBLEM)));
        card(null, lines, report.verdict().level() == Verdict.Level.BROKEN, List.of());

        Map<NoteKind.Group, List<Compatibility.Notice>> groups = report.notices().stream()
            .collect(Collectors.groupingBy(Compatibility.Notice::group, LinkedHashMap::new, Collectors.toList()));
        groups.forEach((group, notices) -> {
            heading(group.title().component().getString());
            notices.forEach(notice -> bullet(notice.text().component().getString(), Card.WHITE));
        });
        if (report.details().isEmpty()) return;

        gap();
        int detailsTop = row();
        widget(Button.builder(Component.translatable(details ? "mcaddon.report.details.hide"
                : "mcaddon.report.details.show"), button -> {
                    details = !details;
                    if (details) rebuildScrolledTo(detailsTop);
                    else rebuildWidgets();
                })
            .bounds(left(), 0, WIDTH, BUTTON_HEIGHT)
            .build());
        nextRow();
        if (details) report.details().forEach(line -> text(line, Card.GREY));
    }
}
