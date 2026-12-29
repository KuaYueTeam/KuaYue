package cn.kycraft.kuayue.driving.editor;

import static cn.kycraft.kuayue.driving.editor.CompilerPaint.*;
import static cn.kycraft.kuayue.driving.editor.CompilerWidgets.*;

import cn.kycraft.kuayue.driving.data.LkjData;
import cn.kycraft.kuayue.driving.data.LkjWorkspace;

import com.lowdragmc.lowdraglib2.gui.ui.UIElement;
import com.lowdragmc.lowdraglib2.gui.ui.elements.TextField;
import net.minecraft.client.resources.language.I18n;

import java.util.*;
import java.util.function.Consumer;

/** Two independent confirmations. A destination checkbox controls all its exits, even on other pages. */
final class CompilerJourneyReview {
    private record Row(String label, List<Integer> children, int index) {}
    private final CompilerDialogs dialogs;
    private final LkjWorkspace.Snapshot review;
    private final Consumer<Map<Integer, Integer>> submit;
    private final List<Row> rows = new ArrayList<>();
    private final Set<Integer> checked = new TreeSet<>();
    private final Map<Integer, String> numbers = new HashMap<>();
    private final Map<Integer, TextField> fields = new HashMap<>();
    private final boolean turns;
    private final int pageSize;
    private int page;
    private String problem = "";

    CompilerJourneyReview(CompilerDialogs dialogs, LkjWorkspace.Snapshot review,
            Consumer<Map<Integer, Integer>> submit) {
        this.dialogs = dialogs;
        this.review = review;
        this.submit = submit;
        var plan = review.plan();
        turns = !plan.turns().isEmpty();
        pageSize = turns ? 12 : 8;
        if (turns) {
            var groups = new LinkedHashMap<UUID, List<Integer>>();
            for (int i = 0; i < plan.turns().size(); i++) {
                var turn = plan.turns().get(i);
                checked.add(i);
                numbers.put(i, String.valueOf(turn.number()));
                var to = review.project().route(turn.target()).orElseThrow();
                groups.computeIfAbsent(to.endStationId(), k -> new ArrayList<>()).add(i);
            }
            groups.forEach((id, indices) -> {
                rows.add(new Row(text("network_to", station(id)), indices, -1));
                for (var i : indices) {
                    var turn = plan.turns().get(i);
                    var from = review.project().route(turn.owner()).orElseThrow();
                    var to = review.project().route(turn.target()).orElseThrow();
                    var exit = java.util.stream.Stream.concat(from.signals().stream(), to.signals().stream())
                            .filter(s -> s.id().equals(turn.exit())).findFirst().orElseThrow();
                    var location = exit.stationId() == null ? text("signal_kind." + exit.kind().name().toLowerCase(Locale.ROOT))
                            : station(exit.stationId());
                    rows.add(new Row(location + "   " + exit.number() + "      "
                            + route(from) + " → " + route(to), List.of(i), i));
                }
            });
        } else {
            for (int i = 0; i < plan.proposals().size(); i++) {
                if (plan.proposals().get(i).checked()) checked.add(i);
                rows.add(new Row("", List.of(i), i));
            }
        }
    }

    private static String text(String key, Object... args) {
        return I18n.get("screen.kuayue.compiler." + key, args);
    }

    private String station(UUID id) {
        return review.project().stations().stream().filter(s -> s.id().equals(id))
                .map(LkjData.Station::name).findFirst().orElse("?");
    }

    private String route(LkjData.Route route) {
        return route.number() + " " + text(route.lineDirection() == LkjData.LineDirection.UP ? "path_up" : "path_down");
    }

    private void capture() {
        fields.forEach((index, field) -> numbers.put(index, field.getValue()));
        fields.clear();
    }

    void show() {
        capture();
        var panel = dialogs.open(text(turns ? "turn_prompt" : "journey_prompt"), 920, 546);
        var body = new UIElement();
        at(panel, body, 20, 48, 880, 416);
        int step = turns ? 34 : 51;
        paint(body, p -> {
            p.frame(0, 0, 880, 416, true);
            p.fill(2, 2, 876, 412, WHITE);
            for (int i = 1; i < pageSize; i++) p.line(2, 4 + step * i, 876, GRID);
        });
        if (rows.isEmpty()) label(body, text("no_new_journeys"), 16, 18, SHADOW);
        for (int i = page * pageSize; i < Math.min(rows.size(), (page + 1) * pageSize); i++) {
            var row = rows.get(i);
            int y = 8 + step * (i % pageSize);
            boolean parent = row.index < 0;
            boolean all = checked.containsAll(row.children);
            boolean partial = !all && row.children.stream().anyMatch(checked::contains);
            int x = turns && !parent ? 54 : 12;
            button(body, "review_row_" + i, all ? "x" : partial ? "-" : "", x, y + (turns ? 0 : 8), 26, 25,
                    () -> {
                        if (all) checked.removeAll(row.children);
                        else checked.addAll(row.children);
                        show();
                    });
            if (!turns) {
                var pair = review.plan().proposals().get(row.index);
                label(body, fit(text("path_up") + "   " + pair.up(), 806), 54, y + 2, BLACK);
                label(body, fit(text("path_down") + "   " + pair.down(), 806), 54, y + 23, BLACK);
            } else {
                label(body, fit(row.label, 566), x + 40, y + 6, parent ? BLUE : BLACK);
                if (!parent) {
                    label(body, text("turn_number"), 678, y + 6, BLACK);
                    fields.put(row.index, input(body, "turn_number_" + row.index, numbers.get(row.index), 792, y, 66, 25));
                }
            }
        }
        int pages = Math.max(1, (rows.size() + pageSize - 1) / pageSize);
        if (pages > 1) {
            if (page > 0) button(panel, "review_prev", text("previous_page"), 20, 490, 94, 30,
                    () -> { page--; show(); });
            label(panel, (page + 1) + " / " + pages, 126, 498, BLACK);
            if (page + 1 < pages) button(panel, "review_next", text("next_page"), 200, 490, 94, 30,
                    () -> { page++; show(); });
        }
        label(panel, fit(problem, 306), 305, 498, 0xffb00000);
        button(panel, "review_cancel", text("cancel"), 626, 490, 126, 30, dialogs::dismiss);
        button(panel, "review_ok", text("ok"), 774, 490, 126, 30, this::confirm);
    }

    private void confirm() {
        capture();
        if (checked.isEmpty()) { dialogs.dismiss(); return; }
        var selected = new LinkedHashMap<Integer, Integer>();
        record Number(UUID owner, UUID exit, int value) {}
        var used = new HashSet<Number>();
        try {
            for (var index : checked) {
                int number = turns ? Integer.parseInt(numbers.get(index).strip()) : 1;
                if (turns) {
                    var turn = review.plan().turns().get(index);
                    if (number < 1 || !used.add(new Number(turn.owner(), turn.exit(), number)))
                        throw new NumberFormatException();
                }
                selected.put(index, number);
            }
        } catch (NumberFormatException invalid) {
            problem = text("turn_invalid");
            show();
            return;
        }
        submit.accept(selected);
    }
}
