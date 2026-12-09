package at.ioexception.mcaddon.client.screen;

import at.ioexception.mcaddon.report.Compatibility;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;

/**
 * How well one add-on works: the verdict first, then what decided it, then what is ignored grouped by
 * what a player notices, and the raw lines behind a Details button.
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
        text(report.verdict().sentence(), report.verdict().level().colour());
        report.problems().forEach(problem -> text(problem, PROBLEM));
        if (!report.notices().isEmpty()) gap();
        report.notices().forEach(notice -> text(notice.line()));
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
        if (details) report.details().forEach(this::text);
    }
}
