package cn.kycraft.kuayue.driving.editor;

import static cn.kycraft.kuayue.driving.editor.CompilerPaint.*;
import static cn.kycraft.kuayue.driving.editor.CompilerWidgets.*;

import cn.kycraft.kuayue.client.ui.ReferenceSelection;

import com.lowdragmc.lowdraglib2.gui.ui.UIElement;
import com.lowdragmc.lowdraglib2.gui.ui.event.UIEvents;

import net.minecraft.client.resources.language.I18n;

import java.util.*;
import java.util.function.*;

/** Reference input with component-owned temporary state and explicit identity updates. */
final class CompilerReferencePicker extends UIElement implements Supplier<String> {
    record Option(String id, String label) {}

    private final ReferenceSelection<Option> state =
            new ReferenceSelection<>(Option::id, Option::label, 7);
    private final UIElement popup;

    CompilerReferencePicker(
            UIElement parent,
            String id,
            String value,
            List<Option> options,
            int x,
            int y,
            int w,
            int h,
            Consumer<String> changed) {
        state.select(value);
        this.popup = new UIElement();
        int popupHeight = 204;
        at(this, popup, 0, h, w, popupHeight);
        popup.style(style -> style.zIndex(60));
        paint(popup, p -> p.frame(0, 0, w, popupHeight, false));
        var filter = input(popup, id + "_filter", "", 4, 4, w - 8, 25);
        var results = new UIElement();
        at(popup, results, 3, 33, w - 6, 168);

        String[] previous = {null};
        Runnable redraw =
                () -> {
                    results.clearAllChildren();
                    state.candidates(options);
                    state.query(filter.getValue());
                    var matches = state.visible();
                    for (int i = 0; i < matches.size(); i++) {
                        var option = matches.get(i);
                        button(
                                results,
                                id + "_option_" + i,
                                fit(option.label(), w - 14),
                                0,
                                i * 24,
                                w - 6,
                                24,
                                false,
                                () -> {
                                    state.select(option.id());
                                    popup.setDisplay(false);
                                    changed.accept(option.id());
                                });
                    }
                    if (matches.isEmpty())
                        label(
                                results,
                                I18n.get("screen.kuayue.compiler.no_matching_objects"),
                                5,
                                5,
                                SHADOW);
                };
        filter.addEventListener(
                UIEvents.TICK,
                event -> {
                    if (!filter.getValue().equals(previous[0])) {
                        previous[0] = filter.getValue();

                        redraw.run();
                    }
                });
        results.addEventListener(
                UIEvents.MOUSE_WHEEL,
                event -> {
                    state.scroll(event.deltaY > 0 ? -3 : 3);
                    redraw.run();
                    event.stopPropagation();
                });
        setId(id);
        at(parent, this, x, y, w, h);
        var control =
                button(
                        this,
                        id + "_button",
                        "",
                        0,
                        0,
                        w,
                        h,
                        () -> {
                            popup.setDisplay(!popup.isDisplayed());
                            if (popup.isDisplayed()) {
                                redraw.run();
                                filter.focus();
                            }
                        });
        paint(
                control,
                p -> {
                    p.frame(0, 0, w, h, true);
                    String text =
                            options.stream()
                                    .filter(option -> option.id().equals(state.selected()))
                                    .map(Option::label)
                                    .findFirst()
                                    .orElse(
                                            state.selected().isBlank()
                                                    ? I18n.get("screen.kuayue.compiler.select")
                                                    : I18n.get(
                                                            "screen.kuayue.compiler.the_reference_is_no_longer_valid_select_it_again"));
                    p.text(fit(text, w - 25), 5, (h - 14) / 2, BLACK);
                    p.arrow(w - 17, h / 2, false, BLACK);
                });
        popup.setDisplay(false);
    }

    public String get() {
        return state.selected();
    }

    void selectReference(String id) {
        state.select(id == null ? "" : id);
    }
}
