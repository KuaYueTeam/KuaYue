package cn.kycraft.kuayue.driving.editor;

import static cn.kycraft.kuayue.driving.editor.CompilerPaint.*;
import static cn.kycraft.kuayue.driving.editor.CompilerWidgets.*;

import cn.kycraft.kuayue.driving.data.LkjData.SignalKind;
import cn.kycraft.kuayue.driving.data.LkjSurveyRefresh.Conflict;
import com.lowdragmc.lowdraglib2.gui.ui.UIElement;
import net.minecraft.client.resources.language.I18n;

import java.util.*;
import java.util.function.Consumer;

/** The whole update is pending until every change has an explicit decision. */
final class CompilerSurveyConflicts {
    private static final int PAGE = 7;
    private final CompilerDialogs dialogs;
    private final List<Conflict> rows;
    private final List<Boolean> answers;
    private final Consumer<List<Boolean>> submit;
    private int page;

    CompilerSurveyConflicts(CompilerDialogs dialogs, List<Conflict> rows, Consumer<List<Boolean>> submit) {
        this.dialogs = dialogs;
        this.rows = rows;
        this.submit = submit;
        answers = new ArrayList<>(Collections.nCopies(rows.size(), null));
    }

    private static String text(String key, Object... args) {
        return I18n.get("screen.kuayue.compiler." + key, args);
    }

    private static String signal(SignalKind kind, String name) {
        return text("signal_kind." + kind.name().toLowerCase(Locale.ROOT)) + " " + name;
    }

    private void choose(int index, boolean value) {
        if (index < 0) Collections.fill(answers, value);
        else answers.set(index, value);
        show();
    }

    void show() {
        var panel = dialogs.open(text("signal_review"), 920, 580);
        var body = new UIElement();
        at(panel, body, 20, 48, 880, 414);
        paint(body, p -> {
            p.frame(0, 0, 880, 414, true);
            p.fill(2, 2, 876, 410, WHITE);
            for (int i = 1; i < PAGE; i++) p.line(2, 4 + 58 * i, 876, GRID);
        });
        for (int i = page * PAGE; i < Math.min(rows.size(), (page + 1) * PAGE); i++) {
            final int index = i;
            var row = rows.get(i);
            int y = 10 + i % PAGE * 58;
            var original = signal(row.kind(), row.original());
            var question = row.replacement() == null ? text("signal_removed", original)
                    : text("signal_replace", original, signal(row.newKind(), row.replacement()));
            label(body, fit(row.route() + "   " + row.at() + " m", 560), 14, y, BLUE);
            label(body, fit(question, 560), 14, y + 22, BLACK);
            var answer = answers.get(i);
            button(body, "yes_" + i, (Boolean.TRUE.equals(answer) ? "[x] " : "") + text("signal_accept"),
                    588, y + 7, 110, 30, () -> choose(index, true));
            button(body, "no_" + i, (Boolean.FALSE.equals(answer) ? "[x] " : "") + text("signal_keep"),
                    710, y + 7, 154, 30, () -> choose(index, false));
        }
        int pages = (rows.size() + PAGE - 1) / PAGE;
        if (pages > 1) {
            if (page > 0) button(panel, "conflict_prev", text("previous_page"), 20, 476, 94, 30,
                    () -> { page--; show(); });
            label(panel, (page + 1) + " / " + pages, 126, 484, BLACK);
            if (page + 1 < pages) button(panel, "conflict_next", text("next_page"), 200, 476, 94, 30,
                    () -> { page++; show(); });
        }
        button(panel, "yes_all", text("signal_accept_all"), 20, 524, 120, 30, () -> choose(-1, true));
        button(panel, "no_all", text("signal_keep_all"), 154, 524, 120, 30, () -> choose(-1, false));
        button(panel, "conflict_cancel", text("cancel"), 626, 524, 126, 30, dialogs::dismiss);
        int remaining = Collections.frequency(answers, null);
        if (remaining > 0) label(panel, text("signal_remaining", remaining), 308, 532, SHADOW);
        else button(panel, "conflict_ok", text("ok"), 774, 524, 126, 30, () -> submit.accept(List.copyOf(answers)));
    }
}
