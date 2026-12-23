package cn.kycraft.kuayue.interlocking.signal.client;

import cn.kycraft.kuayue.interlocking.signal.*;
import cn.kycraft.kuayue.interlocking.signal.SignalConfiguration.Color;
import cn.kycraft.kuayue.interlocking.signal.SignalConfiguration.Lamp;

import com.lowdragmc.lowdraglib2.gui.ui.*;
import com.lowdragmc.lowdraglib2.gui.ui.elements.*;
import com.lowdragmc.lowdraglib2.gui.ui.event.UIEvents;
import com.lowdragmc.lowdraglib2.gui.ui.style.StylesheetManager;
import com.lowdragmc.lowdraglib2.gui.ui.utils.UIElementProvider;

import dev.vfyjxf.taffy.style.TaffyPosition;

import net.minecraft.client.Minecraft;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.player.Player;
import net.neoforged.neoforge.network.PacketDistributor;

import java.util.*;

/** Edits stay local until the server accepts Save. */
public final class SignalConfigurationLayout {
    private final SignalConfigurationMenu menu;
    private final Player player;
    private final UIElement root =
            new UIElement()
                    .addClass("panel_bg")
                    .layout(l -> l.positionType(TaffyPosition.ABSOLUTE).width(600).height(330));
    private final List<List<Lamp>> columns = new ArrayList<>();
    private final List<Set<Integer>> breaks = new ArrayList<>();
    private boolean high, top;
    private int lift, yaw, indicator;
    private static final List<String> INDICATORS =
            List.of("不装", "自动", "反方向", "二方向", "三方向", "四方向", "五方向", "六方向", "七方向");
    private final UIElement controls =
            new UIElement().layout(l -> l.widthPercent(100).heightPercent(100));
    private final SignalConfigurationPreview preview = new SignalConfigurationPreview();
    private boolean refresh, division;
    private String signalNumber = "";
    private SignalConfiguration draft;

    private SignalConfigurationLayout(SignalConfigurationMenu menu, Player player) {
        this.menu = menu;
        this.player = player;
        root.addChild(controls);
        root.addChild(
                preview.layout(
                        l ->
                                l.positionType(TaffyPosition.ABSOLUTE)
                                        .left(404)
                                        .top(34)
                                        .width(184)
                                        .height(262)));
        preview.setDisplay(false);
    }

    public static ModularUI build(SignalConfigurationMenu menu, Player player) {
        var layout = new SignalConfigurationLayout(menu, player);
        var screen = new UIElement().layout(l -> l.widthPercent(100).heightPercent(100));
        screen.addChild(layout.root);
        layout.root.addEventListener(
                UIEvents.TICK,
                e -> {
                    if (layout.columns.isEmpty() && menu.configuration != null) {
                        layout.division = menu.configuration.division();
                        layout.signalNumber = menu.number == null ? "" : menu.number;
                        layout.load(menu.configuration);
                    } else if (layout.refresh) layout.rebuild();
                    else if (layout.draft != null
                            && layout.preview.isDisplayed()
                            && layout.preview.indicatorMask() != menu.indicatorMask)
                        layout.preview.show(layout.draft, menu.indicatorMask, layout.signalNumber);
                });
        return ModularUI.of(
                UI.of(
                        screen,
                        List.of(StylesheetManager.INSTANCE.getStylesheetSafe(StylesheetManager.MC)),
                        size -> {
                            float scale =
                                    Math.min(1f, Math.min(size.width / 600f, size.height / 330f));
                            layout.root.layout(
                                    l ->
                                            l.left((size.width - 600 * scale) / 2)
                                                    .top((size.height - 330 * scale) / 2));
                            layout.root.transform(t -> t.pivot(0, 0).scale(scale));
                            return size;
                        }),
                player);
    }

    private void load(SignalConfiguration value) {
        columns.clear();
        breaks.clear();
        for (var c : value.columns()) {
            columns.add(new ArrayList<>(c.lamps()));
            breaks.add(new HashSet<>(c.breaks()));
        }
        high = value.highPost();
        top = value.alignTop();
        lift = value.lift();
        yaw = value.yaw();
        division = value.division();
        indicator = value.indicator();
        rebuild();
    }

    private void updatePreview() {
        var parsed = new ArrayList<SignalConfiguration.Column>();
        for (int i = 0; i < columns.size(); i++)
            parsed.add(new SignalConfiguration.Column(columns.get(i), breaks.get(i)));
        draft = new SignalConfiguration(parsed, high, top, lift, yaw, division, indicator);
        preview.show(draft, menu.indicatorMask, signalNumber);
    }

    private void templates() {
        preview.setDisplay(false);
        controls.clearAllChildren();
        label(menu.preset.title + "信号机灯型", 12, 10, 560);
        var choices = menu.preset.choices();
        int width = 576 / choices.size();
        for (int i = 0; i < choices.size(); i++) {
            var preset = choices.get(i);
            int x = 12 + i * width;
            boolean paired = choices.size() > 1;
            label(paired ? preset.title : "预设", x, 29, width - 8);
            if (!paired) label("灯位", x + 292, 29, 220);
            templateRows(preset, x, width, paired);
        }
        button("返回编辑", 479, 300, 108, this::rebuild);
    }

    private void templateRows(SignalConfiguration.Preset preset, int x, int width, boolean paired) {
        int row = 0;
        for (var template : preset.templates) {
            int y = 43 + row++ * (paired ? 32 : 20);
            var v = template.layout();
            String codes =
                    String.join(
                            "   /   ",
                            v.columns().stream().map(SignalConfiguration.Column::codes).toList());
            button(
                    template.title(),
                    x,
                    y,
                    paired ? width - 6 : 280,
                    () -> load(template.applyTo(draft)));
            int detailsY = y + (paired ? 19 : 4);
            label(codes, x + (paired ? 4 : 292), detailsY, 232);
            if (template.matches(draft)) label("当前", x + width - 34, detailsY, 28);
        }
    }

    private void rebuild() {
        updatePreview();
        refresh = false;
        controls.clearAllChildren();
        label(
                menu.preset.describe(draft),
                12,
                9,
                menu.preset == SignalConfiguration.Preset.PASSING
                        ? 274
                        : menu.preset.exit() ? 221 : 386);
        if (menu.preset.exit()) {
            label("进路表示器", 236, 9, 67);
            at(
                    new Selector<String>()
                            .selectorStyle(style -> style.maxItemCount(9))
                            .setCandidates(INDICATORS)
                            .setSelected(INDICATORS.get(indicator + 1), false)
                            .setOnValueChanged(
                                    v -> {
                                        indicator = INDICATORS.indexOf(v) - 1;
                                        updatePreview();
                                    }),
                    305,
                    8,
                    91,
                    18);
        }
        if (menu.preset == SignalConfiguration.Preset.PASSING)
            label(menu.configuration.division() ? "分管信号机" : "未绑定管界标", 292, 10, 104);
        button("选择灯型", 404, 8, 86, this::templates);
        button("恢复默认", 497, 8, 90, () -> load(menu.preset.configuration()));
        button(
                columns.size() == 1 ? "单柱" : "双柱",
                12,
                43,
                112,
                () -> {
                    if (columns.size() == 1) {
                        columns.add(new ArrayList<>(List.of(unused(Color.B, false))));
                        breaks.add(new HashSet<>());
                    } else {
                        columns.removeLast();
                        breaks.removeLast();
                    }
                    rebuild();
                });
        button(
                high ? "高柱" : "矮型",
                130,
                43,
                78,
                () -> {
                    high = !high;
                    rebuild();
                });
        if (columns.size() > 1)
            button(
                    top ? "顶部对齐" : "底部对齐",
                    214,
                    43,
                    100,
                    () -> {
                        top = !top;
                        rebuild();
                    });
        var numberBox = new TextField();
        numberBox.textFieldStyle(s -> s.placeholder(Component.literal("编号")));
        numberBox.setValue(signalNumber, false);
        numberBox.setTextResponder(
                s -> {
                    String next = s.strip();
                    if (next.length() > 32) next = next.substring(0, 32);
                    signalNumber = next;
                    updatePreview();
                });
        at(numberBox, 320, 43, 76, 18);
        label("抬高 " + lift + " px", 12, 68, 115);
        button(
                "−",
                128,
                64,
                24,
                () -> {
                    lift = Math.max(0, lift - 4);
                    rebuild();
                });
        button(
                "+",
                156,
                64,
                24,
                () -> {
                    lift = Math.min(128, lift + 4);
                    rebuild();
                });
        label("旋转 " + yaw + "°", 206, 68, 90);
        button(
                "−",
                300,
                64,
                24,
                () -> {
                    yaw = Math.floorMod(yaw - 15, 360);
                    rebuild();
                });
        button(
                "+",
                328,
                64,
                24,
                () -> {
                    yaw = (yaw + 15) % 360;
                    rebuild();
                });
        for (int col = 0; col < columns.size(); col++) column(col);
        var status =
                new UIElement()
                        .style(
                                s ->
                                        s.backgroundTexture(
                                                (g, mx, my, x, y, w, h, pt) -> {
                                                    if (draft.equals(menu.configuration)
                                                            && java.util.Objects.equals(
                                                                    signalNumber, menu.number))
                                                        g.drawString(
                                                                Minecraft.getInstance().font,
                                                                menu.message,
                                                                (int) x,
                                                                (int) y,
                                                                0xff306336,
                                                                false);
                                                }));
        at(status, 405, 309, 43, 12);
        button(
                "保存",
                450,
                304,
                64,
                () ->
                        PacketDistributor.sendToServer(
                                new SignalConfigurationPackets.Save(
                                        player.containerMenu.containerId, draft, signalNumber)));
        button("关闭", 520, 304, 68, player::closeContainer);
    }

    private void column(int c) {
        int x = 12 + c * 194;
        var items = columns.get(c);
        var split = breaks.get(c);
        label(columns.size() == 1 ? "灯位" : c == 0 ? "左柱" : "右柱", x, 92, 180);
        label("编号", x + 61, 92, 37);
        for (int row = 0; row < items.size(); row++) {
            int r = row, y = 108 + r * 19;
            Lamp lamp = items.get(r);
            var color =
                    new Selector<Color>()
                            .setCandidateUIProvider(
                                    UIElementProvider.text(
                                            v ->
                                                    v == null
                                                            ? Component.empty()
                                                            : Component.literal(
                                                                    (v == lamp.color()
                                                                                    ? lamp.code()
                                                                                    : v.name())
                                                                            + " "
                                                                            + v.title)))
                            .setCandidates(List.of(Color.values()))
                            .selectorStyle(style -> style.maxItemCount(7))
                            .setSelected(lamp.color(), false)
                            .setOnValueChanged(
                                    v -> {
                                        if (lamp.color() != v) {
                                            items.set(r, unused(v, lamp.flashing()));
                                            refresh = true;
                                        }
                                    });
            at(color, x, y, 60, 18);
            at(numberSelector(items, r), x + 61, y, 37, 18);
            if (lamp.color() != Color.K)
                button(
                        lamp.flashing() ? "闪" : "常",
                        x + 99,
                        y,
                        16,
                        () -> {
                            items.set(r, lamp.withFlashing(!lamp.flashing()));
                            rebuild();
                        });
            if (r > 0)
                button(
                        split.contains(r) ? "合" : "分",
                        x + 116,
                        y,
                        16,
                        () -> {
                            if (!split.remove(r)) split.add(r);
                            rebuild();
                        });
            button(
                    "↑",
                    x + 133,
                    y,
                    16,
                    () -> {
                        if (r > 0) Collections.swap(items, r, r - 1);
                        rebuild();
                    });
            button(
                    "↓",
                    x + 150,
                    y,
                    16,
                    () -> {
                        if (r + 1 < items.size()) Collections.swap(items, r, r + 1);
                        rebuild();
                    });
            button(
                    "×",
                    x + 167,
                    y,
                    16,
                    () -> {
                        if (items.size() <= 1) return;
                        items.remove(r);
                        // Removing a group's first lens leaves the split on the next surviving
                        // lens.
                        var remaining = new HashSet<Integer>();
                        for (int i : split) {
                            int at = i > r ? i - 1 : i;
                            if (at > 0 && at < items.size()) remaining.add(at);
                        }
                        breaks.set(c, remaining);
                        rebuild();
                    });
        }
        if (items.size() < SignalConfiguration.MAX_LAMPS)
            button(
                    "+ 灯位",
                    x,
                    108 + items.size() * 19 + 2,
                    182,
                    () -> {
                        items.add(new Lamp("K"));
                        rebuild();
                    });
    }

    // Build the long list only for the number picker being opened.
    private Selector<String> numberSelector(List<Lamp> items, int row) {
        Lamp lamp = items.get(row);
        String selected = lamp.number().isEmpty() ? "–" : lamp.number();
        var number =
                new Selector<String>()
                        .setCandidates(List.of(selected))
                        .setSelected(selected, false)
                        .setOnValueChanged(
                                n -> {
                                    items.set(row, lamp.withNumber(n.equals("–") ? "" : n));
                                    refresh = true;
                                });
        number.addEventListener(
                UIEvents.MOUSE_DOWN,
                e -> {
                    if (number.getCandidates().size() > 1) return;
                    var options = new ArrayList<String>();
                    for (int i = 0; i < 100; i++) {
                        String suffix = i == 0 ? "" : String.valueOf(i);
                        String candidate = lamp.color().name() + suffix;
                        if (candidate.equals(lamp.id()) || !used(candidate))
                            options.add(i == 0 ? "–" : suffix);
                    }
                    number.setCandidates(options);
                },
                true);
        return number;
    }

    private boolean used(String id) {
        return columns.stream().flatMap(List::stream).anyMatch(l -> l.id().equals(id));
    }

    private Lamp unused(Color color, boolean flashing) {
        if (color == Color.K) return new Lamp("K");
        String id = color.name();
        int i = 0;
        while (used(id)) id = color.name() + ++i;
        return new Lamp(id + (flashing ? "S" : ""));
    }

    private void label(String text, int x, int y, int w) {
        var label = new Label();
        label.setText(Component.literal(text).withStyle(net.minecraft.ChatFormatting.DARK_GRAY));
        at(label, x, y, w, 12);
    }

    private void button(String text, int x, int y, int w, Runnable action) {
        at(new Button().setText(text, false).setOnClick(e -> action.run()), x, y, w, 18);
    }

    private void at(UIElement element, int x, int y, int w, int h) {
        if (element instanceof Selector<?> selector) {
            selector.dialog.addEventListener(
                    UIEvents.LAYOUT_CHANGED,
                    e -> {
                        if (e.target == selector.dialog) alignPopup(selector);
                    });
        }
        controls.addChild(
                element.layout(
                        l ->
                                l.positionType(TaffyPosition.ABSOLUTE)
                                        .left(x)
                                        .top(y)
                                        .width(w)
                                        .height(h)));
    }

    // LDLib attaches popups to the unscaled screen. Correct only the remaining offset
    // because newer versions already convert the anchor to screen coordinates.
    private static void alignPopup(Selector<?> selector) {
        var ui = selector.getModularUI();
        if (ui == null || !selector.isOpen()) return;
        var popup = selector.dialog;
        var anchor = selector.getWorldMouse(
                selector.getPositionX(), selector.getPositionY() + selector.getSizeHeight());
        float x = Math.max(0, Math.min(anchor.x, ui.getScreenWidth() - popup.getSizeWidth()));
        float y = Math.max(0, Math.min(anchor.y, ui.getScreenHeight() - popup.getSizeHeight()));
        popup.transform(t -> t.translate(x - popup.getPositionX(), y - popup.getPositionY()));
    }
}
