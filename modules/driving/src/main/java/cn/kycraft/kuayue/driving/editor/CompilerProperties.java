package cn.kycraft.kuayue.driving.editor;

import static cn.kycraft.kuayue.driving.editor.CompilerPaint.*;
import static cn.kycraft.kuayue.driving.editor.CompilerWidgets.*;

import cn.kycraft.kuayue.driving.data.*;
import cn.kycraft.kuayue.driving.data.LkjProjectEdits.*;

import com.lowdragmc.lowdraglib2.gui.ui.UIElement;
import com.lowdragmc.lowdraglib2.gui.ui.event.UIEvents;

import net.minecraft.client.resources.language.I18n;

import java.util.*;
import java.util.function.*;

/** Ordinary property form. Draft values and pagination belong to the form instance. */
final class CompilerProperties {
    record Context(
            LkjData.Project project,
            UUID routeId,
            Function<String, String> routeLabel,
            BiFunction<String, Map<String, String>, List<CompilerReferencePicker.Option>> references,
            Consumer<Map<String, String>> save,
            Runnable delete) {}

    private static final int FIELD_TOP = 8, FIELD_SLOT = 50, END = 358, PAGER_Y = 362, SAVE_Y = 394;
    private final UIElement parent;
    private final Context context;
    private final Row row;

    CompilerProperties(UIElement parent, Context context, Row row) {
        this.parent = parent;
        this.context = context;
        this.row = row;
    }

    void show(Map<String, String> initial, int page) {
        parent.clearAllChildren();
        var schema = LkjRecordSchema.fields(row.kind());
        var binding = new CompilerFormBinding(row.kind(), initial);
        List<String> order =
                row.kind() == Kind.TRACK
                        ? List.of(
                                "number",
                                "entryDistance",
                                "exitDistance",
                                "correctionDistance",
                                "entrySignal",
                                "exitSignal",
                                "mainExitSignal",
                                "station",
                                "name",
                                "entryTurnoutAt",
                                "exitTurnoutAt",
                                "from",
                                "to",
                                "mainLine")
                        : schema.stream().map(LkjRecordSchema.Field::id).toList();
        var form = new UIElement();
        at(parent, form, 0, 0, 614, END);
        for (int slot = 0; slot < 7 && page * 7 + slot < order.size(); slot++) {
            String id = order.get(page * 7 + slot);
            var field = LkjRecordSchema.field(row.kind(), id);
            int displayIndex = schema.indexOf(field);
            var group = new UIElement();
            at(form, group, 0, FIELD_TOP + slot * FIELD_SLOT, 610, FIELD_SLOT);
            label(group, I18n.get(field.labelKey()), 12, 0, BLACK);
            if ((row.kind() == Kind.CHOICE || row.kind() == Kind.COMBINATION)
                    && id.equals("direction")) {
                label(
                        group,
                        I18n.get(
                                "screen.kuayue.compiler.use_the_target_route_s_traversal_direction"),
                        25,
                        20,
                        BLUE);
                continue;
            }
            if (row.kind() == Kind.TRACK && id.equals("mainLine")) {
                label(
                        group,
                        I18n.get(
                                initial.get(id).equals("true")
                                        ? "screen.kuayue.compiler.main_line"
                                        : "screen.kuayue.compiler.siding"),
                        25,
                        20,
                        BLUE);
                continue;
            }
            String controlId = "record_field_" + displayIndex;
            if (field.reference() != LkjRecordSchema.Reference.NONE) {
                var picker =
                        new CompilerReferencePicker(
                                group,
                                controlId,
                                initial.get(id),
                                context.references().apply(id, binding.snapshot()),
                                25,
                                18,
                                510,
                                24,
                                value -> {
                                    var changed = binding.snapshot();
                                    changed.put(id, value);
                                    if (row.kind() == Kind.COMBINATION
                                            && id.equals("switchSignal")) {
                                        changed.put("branchChoice", "");
                                        changed.put("sidingChoice", "");
                                        show(changed, page);
                                    } else if (row.kind() == Kind.TRACK && id.equals("station")) {
                                        for (String signal :
                                                List.of(
                                                        "entrySignal",
                                                        "exitSignal",
                                                        "mainExitSignal")) changed.put(signal, "");
                                        show(changed, page);
                                    }
                                });
                binding.bind(id, picker);
            } else if (field.choices().isEmpty()) {
                var input =
                        input(
                                group,
                                controlId,
                                initial.get(id),
                                25,
                                18,
                                row.kind() == Kind.SIGNAL && id.equals("number")
                                                || row.kind() == Kind.STATION && id.equals("name")
                                        ? 260
                                        : 180,
                                24);
                binding.bind(id, input::getValue);
            } else
                binding.bind(
                        id,
                        choice(
                                group,
                                controlId,
                                initial.get(id),
                                field.choices(),
                                25,
                                18,
                                180,
                                24));
            if (row.kind() == Kind.SIGNAL && id.equals("station"))
                form.addEventListener(
                        UIEvents.TICK,
                        event -> group.setDisplay(!binding.value("kind").equals("BLOCK")));
        }
        Supplier<Map<String, String>> edited =
                () -> {
                    var current = binding.snapshot();
                    if (row.kind() == Kind.SIGNAL && current.get("kind").equals("BLOCK"))
                        current.put("station", "");
                    if (row.kind() == Kind.CHOICE || row.kind() == Kind.COMBINATION)
                        context.project().routes().stream()
                                .filter(
                                        target ->
                                                target.id().toString().equals(current.get("route")))
                                .findFirst()
                                .ifPresent(
                                        target ->
                                                current.put(
                                                        "direction", target.direction().name()));
                    return current;
                };
        var route = context.project().route(context.routeId()).orElse(null);
        if (row.kind() == Kind.TRACK && row.index() >= 0 && route != null) {
            var track = route.tracks().get(row.index());
            label(
                    parent,
                    fit(
                            I18n.get("screen.kuayue.compiler.route_containing_this_track_position")
                                    + context.routeLabel()
                                            .apply(String.valueOf(track.pathRouteId())),
                            570),
                    14,
                    END,
                    SHADOW);
        }
        if (order.size() > 7) {
            label(
                    parent,
                    I18n.get("screen.kuayue.compiler.track_properties")
                            + (page + 1)
                            + "/"
                            + ((order.size() + 6) / 7),
                    14,
                    PAGER_Y + 6,
                    BLUE);
            if (page > 0)
                button(
                        parent,
                        "properties_previous",
                        I18n.get("screen.kuayue.compiler.previous_page"),
                        240,
                        PAGER_Y,
                        100,
                        26,
                        () -> show(edited.get(), page - 1));
            if ((page + 1) * 7 < order.size())
                button(
                        parent,
                        "properties_next",
                        I18n.get("screen.kuayue.compiler.next_page"),
                        355,
                        PAGER_Y,
                        100,
                        26,
                        () -> show(edited.get(), page + 1));
        }
        button(
                parent,
                "record_apply",
                I18n.get("screen.kuayue.compiler.save_record"),
                230,
                SAVE_Y,
                140,
                30,
                () -> context.save().accept(edited.get()));
        if (row.index() >= 0)
            button(
                    parent,
                    "record_delete",
                    I18n.get("screen.kuayue.compiler.delete_record"),
                    395,
                    SAVE_Y,
                    140,
                    30,
                    context.delete());
    }
}
