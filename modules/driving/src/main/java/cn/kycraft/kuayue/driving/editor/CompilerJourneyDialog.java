package cn.kycraft.kuayue.driving.editor;

import static cn.kycraft.kuayue.driving.data.LkjData.LineDirection.*;
import static cn.kycraft.kuayue.driving.editor.CompilerJourneySelection.Tool.*;
import static cn.kycraft.kuayue.driving.editor.CompilerPaint.BLACK;
import static cn.kycraft.kuayue.driving.editor.CompilerPaint.SHADOW;
import static cn.kycraft.kuayue.driving.editor.CompilerPaint.BLUE;
import static cn.kycraft.kuayue.driving.editor.CompilerWidgets.*;

import cn.kycraft.kuayue.driving.data.LkjData.LineDirection;
import cn.kycraft.kuayue.driving.data.LkjWorkspace;
import cn.kycraft.kuayue.driving.editor.CompilerReferencePicker.Option;
import cn.kycraft.kuayue.interlocking.survey.PaperMapView;

import com.lowdragmc.lowdraglib2.gui.ui.UIElement;
import net.minecraft.client.resources.language.I18n;

import java.util.*;
import java.util.function.Consumer;
import java.util.stream.Collectors;

/** The network stays mounted when a station, travel direction or path is selected. */
final class CompilerJourneyDialog {
    record Submission(UUID normal, UUID up, UUID down, String name) {}

    private final CompilerDialogs dialogs;
    private final LkjWorkspace.Snapshot review;
    private final CompilerJourneySelection draft;
    private final Consumer<Submission> submit;
    private final UIElement side = new UIElement(), tools = new UIElement();
    private final UIElement actions = new UIElement(), problem = new UIElement();
    private final List<Option> stations = new ArrayList<>();
    private Map<UUID, Integer> colors = Map.of();

    CompilerJourneyDialog(CompilerDialogs dialogs, LkjWorkspace.Snapshot review, UUID journey,
            Consumer<Submission> submit) {
        this.dialogs = dialogs;
        this.review = review;
        this.submit = submit;
        draft = new CompilerJourneySelection(review.project(), journey, review.importOptions(), review.plan());
        var all = review.plan().map().stations();
        var names = new HashSet<String>();
        var repeated = new HashSet<String>();
        for (var station : all) if (!names.add(station.name())) repeated.add(station.name());
        for (var station : all) stations.add(new Option(station.id().toString(), station.name()
                + (repeated.contains(station.name()) ? " #" + station.id().toString().substring(0, 6) : "")));
    }

    private static String text(String key, Object... args) {
        return I18n.get("screen.kuayue.compiler." + key, args);
    }

    void show() {
        var panel = dialogs.open(text("network"), 1280, 648);
        at(panel, tools, 18, 40, 1244, 32);
        var map = PaperMapView.network(review.plan().map(), () -> colors, id -> {
            if (draft.tool == BROWSE) return;
            draft.pick(id);
            redraw();
        });
        at(panel, map, 18, 82, 794, 502);
        at(panel, side, 830, 82, 432, 406);
        var name = input(panel, "import_name", "", 932, 498, 330, 28);
        label(panel, text("journey_name_label"), 830, 505, BLACK);
        at(panel, problem, 830, 540, 432, 40);
        at(panel, actions, 634, 600, 458, 30);
        Consumer<UUID> save = normal -> {
            problem.clearAllChildren();
            if (!draft.ready()) {
                label(problem, fit(text("select_complete_routes_in_both_directions"), 428), 0, 4, 0xffad0000);
                return;
            }
            submit.accept(new Submission(normal, draft.choice(UP), draft.choice(DOWN), name.getValue()));
        };
        if (draft.normal != null)
            button(actions, "import_update", text("update_pair", review.project().journey(draft.normal).orElseThrow().number()),
                    0, 0, 236, 30, () -> save.accept(draft.normal));
        button(actions, "import_confirm", text("network_add"), 254, 0, 204, 30, () -> save.accept(null));
        button(panel, "import_cancel", text("cancel"), 1110, 600, 152, 30, dialogs::dismiss);
        label(panel, text("network_help"), 18, 608, SHADOW);
        redraw();
    }

    private void redraw() {
        actions.setDisplay(!draft.compare);
        problem.clearAllChildren();
        tools.clearAllChildren();
        side.clearAllChildren();
        colors = draft.colors();
        int x = 0;
        for (var tool : CompilerJourneySelection.Tool.values()) {
            String key = "network_" + tool.name().toLowerCase(Locale.ROOT);
            int w = tool == SELECT ? 178 : 110;
            button(tools, key, (draft.tool == tool ? "✓ " : "") + text(key), x, 0, w, 30,
                    () -> { draft.tool = tool; draft.compare = false; redraw(); });
            x += w + 5;
        }
        button(tools, "network_clear", text("network_clear"), x, 0, 130, 30, () -> { draft.clear(); redraw(); });
        if (draft.normal != null) button(tools, "network_restore", text("network_restore"), x + 135, 0, 195, 30,
                () -> { draft.restore(); redraw(); });
        if (review.plan().focus() != null) button(tools, "network_compare",
                text(draft.compare ? "network_current" : "network_compare"), x + 336, 0, 202, 30,
                () -> { draft.compare = !draft.compare; draft.tool = BROWSE; redraw(); });
        label(side, text("network_order"), 0, 4, BLACK);
        station(START, draft.start, 34);
        station(END, draft.end, 76);
        path(UP, 128);
        path(DOWN, 178);
        for (var direction : LineDirection.values()) {
            boolean up = direction == UP;
            var key = up ? "network_up" : "network_down";
            button(side, key, (draft.direction == direction ? "✓ " : "") + text(key), up ? 0 : 220, 234, 210, 30,
                    () -> { draft.direction = direction; draft.tool = draft.compare ? BROWSE : VIA; redraw(); });
        }
        if (draft.compare) {
            var route = review.project().journey(draft.normal).orElseThrow().routeId(draft.direction);
            var old = review.project().route(route).orElseThrow();
            label(side, text("network_compare"), 0, 280, BLACK);
            label(side, fit(old.name(), 425), 0, 316, BLUE);
            label(side, fit(old.lineName() + "   " + Math.round(old.length()) + " m", 425), 0, 345, BLACK);
            return;
        }
        String via = draft.via().stream().map(id -> stations.stream().filter(s -> s.id().equals(id.toString()))
                        .findFirst().orElseThrow().label()).collect(Collectors.joining(" → "));
        label(side, fit(text("network_via") + "  " + via, 425), 0, 280, BLACK);
        var paths = draft.paths(draft.direction);
        var active = paths.stream().filter(o -> o.id().equals(draft.choice(draft.direction))).findFirst();
        if (active.isPresent()) {
            label(side, fit(active.get().pathName(), 425), 0, 316, BLUE);
            label(side, fit(active.get().lineName() + "   " + Math.round(active.get().length()) + " m", 425),
                    0, 345, BLACK);
        } else if (draft.start != null && draft.end != null) {
            label(side, fit(text("network_choices", paths.size()), 425), 0, 316, SHADOW);
        }
    }

    private void station(CompilerJourneySelection.Tool tool, UUID id, int y) {
        var key = tool == START ? "start" : "end";
        label(side, text("network_" + key), 0, y + 6, BLACK);
        new CompilerReferencePicker(side, "import_" + key, Objects.toString(id, ""), stations, 88, y, 342, 28,
                value -> { draft.tool = tool; draft.pick(UUID.fromString(value)); redraw(); });
    }

    private void path(LineDirection direction, int y) {
        var key = direction == UP ? "up" : "down";
        label(side, text("path_" + key), 0, y + 6, BLACK);
        var options = draft.paths(direction).stream().map(o -> new Option(o.id().toString(),
                o.lineName() + "  " + o.pathName())).toList();
        new CompilerReferencePicker(side, "import_" + key, Objects.toString(draft.choice(direction), ""),
                options, 88, y, 342, 28, value -> {
                    draft.choose(direction, UUID.fromString(value));
                    redraw();
                });
    }
}
