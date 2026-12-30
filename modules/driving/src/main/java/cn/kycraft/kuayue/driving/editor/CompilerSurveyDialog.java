package cn.kycraft.kuayue.driving.editor;

import static cn.kycraft.kuayue.driving.data.LkjSurveyUpdate.Change.*;
import static cn.kycraft.kuayue.driving.data.LkjSurveyUpdate.Decision.*;
import static cn.kycraft.kuayue.driving.data.LkjWorkspace.Operation.*;
import static cn.kycraft.kuayue.driving.editor.CompilerPaint.*;
import static cn.kycraft.kuayue.driving.editor.CompilerWidgets.*;

import cn.kycraft.kuayue.driving.data.LkjSurveyUpdate.*;
import cn.kycraft.kuayue.driving.data.LkjWorkspace;

import com.lowdragmc.lowdraglib2.gui.ui.UIElement;
import com.lowdragmc.lowdraglib2.gui.ui.event.UIEvents;
import net.minecraft.client.resources.language.I18n;

import java.util.*;
import java.util.function.Consumer;

/** A paged review of one scan or the saved project library. Changes stay local until applied. */
final class CompilerSurveyDialog {
    private static final int PAGE = 10;
    private final CompilerDialogs dialogs;
    private final LkjWorkspace.Snapshot review;
    private final Consumer<LkjWorkspace.Operation> open;
    private final Consumer<List<Decision>> apply;
    private final List<Decision> decisions;
    private final Set<String> repeated = new HashSet<>();
    private final Map<Integer, Decision> beforeRemoval = new HashMap<>();
    private int page;

    CompilerSurveyDialog(CompilerDialogs dialogs, LkjWorkspace.Snapshot review,
            Consumer<LkjWorkspace.Operation> open, Consumer<List<Decision>> apply) {
        this.dialogs = dialogs;
        this.review = review;
        this.open = open;
        this.apply = apply;
        decisions = new ArrayList<>();
        var names = new HashSet<String>();
        for (var row : review.surveyRows()) {
            decisions.add(row.proposed());
            if (!names.add(row.name())) repeated.add(row.name());
        }
    }

    private static String text(String key, Object... args) {
        return I18n.get("screen.kuayue.compiler." + key, args);
    }

    void show() {
        var panel = dialogs.open(text("survey_title"), 900, 536);
        var rows = review.surveyRows();
        label(panel, fit(review.status().getString(), 846), 24, 44, BLACK);
        var body = new UIElement();
        at(panel, body, 22, 72, 856, 352);
        paint(body, p -> {
            p.frame(0, 0, 856, 352, true);
            p.fill(2, 2, 852, 348, WHITE);
            for (int i = 1; i < PAGE; i++) p.line(2, 6 + 34 * i, 852, GRID);
        });
        if (rows.isEmpty()) label(body, text("survey_empty"), 18, 20, SHADOW);
        for (int i = page * PAGE; i < Math.min(rows.size(), (page + 1) * PAGE); i++)
            row(body, rows.get(i), i);
        int pages = Math.max(1, (rows.size() + PAGE - 1) / PAGE);
        if (pages > 1) {
            body.addEventListener(UIEvents.MOUSE_WHEEL, event -> {
                page = Math.clamp(page + (event.deltaY > 0 ? -1 : 1), 0, pages - 1);
                event.stopPropagation();
                show();
            });
            if (page > 0) button(panel, "survey_prev", text("previous_page"), 22, 434, 100, 26,
                    () -> { page--; show(); });
            label(panel, (page + 1) + " / " + pages, 144, 440, BLACK);
            if (page + 1 < pages) button(panel, "survey_next", text("next_page"), 244, 434, 100, 26,
                    () -> { page++; show(); });
        }

        int removed = beforeRemoval.size();
        boolean changed = removed > 0 || decisions.contains(USE_SCAN);
        if (removed > 0) label(panel, text("survey_remove_count", removed), 408, 440, 0xffb00000);
        if (changed) {
            button(panel, "survey_apply", text("survey_apply"), 490, 480, 208, 32,
                    () -> apply.accept(List.copyOf(decisions)));
            button(panel, "survey_cancel", text("cancel"), 718, 480, 160, 32,
                    () -> open.accept(SURVEY_LIBRARY));
        } else {
            button(panel, "survey_scan", text("survey_scan"), 22, 480, 228, 32,
                    () -> open.accept(SURVEY_PREVIEW));
            if (rows.stream().anyMatch(row -> row.change() != ADDED)) {
                button(panel, "survey_auto", text("survey_auto"), 264, 480, 212, 32,
                        () -> open.accept(FIND_JOURNEYS));
                button(panel, "survey_routes", text("survey_routes"), 490, 480, 208, 32,
                        () -> open.accept(IMPORT_OPTIONS));
            }
            button(panel, "survey_close", text("back"), 718, 480, 160, 32, dialogs::dismiss);
        }
    }

    private void row(UIElement body, Row row, int index) {
        int y = 10 + 34 * (index % PAGE);
        var selection = decisions.get(index);
        boolean removed = selection == REMOVE;
        boolean selectable = row.change() == UPDATED || row.change() == ADDED;
        boolean skipped = selectable && selection == KEEP;
        String mark = removed ? "-" : skipped ? " " : row.change() == ADDED ? "+" : "x";
        if (selectable && !removed)
            button(body, "survey_select_" + index, mark, 12, y, 28, 26,
                    () -> { decisions.set(index, skipped ? USE_SCAN : KEEP); show(); });
        else label(body, "[" + mark + "]", 16, y + 6, removed ? 0xffb00000 : BLACK);
        String title = row.name();
        if (title.isBlank() || repeated.contains(title)) title += " #" + row.id().toString().substring(0, 8);
        label(body, text(row.station() ? "kind.station" : "survey_interval"), 58, y + 6, SHADOW);
        label(body, fit(title, 384), 154, y + 6, removed ? SHADOW : BLACK);
        String action = removed ? "remove" : skipped ? "skip" : row.change().name().toLowerCase(Locale.ROOT);
        label(body, text("survey_" + action), 554, y + 6,
                removed ? 0xffb00000 : selection == USE_SCAN ? BLUE : BLACK);
        if (row.change() != ADDED)
            button(body, "survey_remove_" + index, text(removed ? "undo" : "delete"), 732, y, 108, 26,
                    () -> {
                        if (removed) decisions.set(index, beforeRemoval.remove(index));
                        else beforeRemoval.put(index, decisions.set(index, REMOVE));
                        show();
                    });
    }
}
