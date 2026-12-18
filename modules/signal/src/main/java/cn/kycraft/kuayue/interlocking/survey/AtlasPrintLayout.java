package cn.kycraft.kuayue.interlocking.survey;

import com.lowdragmc.lowdraglib2.gui.ui.*;
import com.lowdragmc.lowdraglib2.gui.ui.elements.*;
import com.lowdragmc.lowdraglib2.gui.ui.event.UIEvents;
import com.lowdragmc.lowdraglib2.gui.ui.style.StylesheetManager;
import com.lowdragmc.lowdraglib2.math.Size;

import dev.vfyjxf.taffy.style.TaffyPosition;

import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.player.Player;
import net.neoforged.neoforge.network.PacketDistributor;

import java.util.*;

/** Choice is local to this print job. The source atlas never changes page or loses an item. */
final class AtlasPrintLayout {
    private final Player player;
    private final PaperMenu menu;
    private final UIElement root =
            new UIElement().addClass("panel_bg").layout(l -> l.width(314).height(238));
    private final ScrollerView rows = new ScrollerView();
    private final Label status = new Label();
    private final BitSet chosen = new BitSet();
    private PaperDiagram diagram = new PaperDiagram();
    private long version = -1;
    private UUID focus;
    private List<UUID> candidates = List.of();
    private boolean dirty;
    private final Map<UUID, Button> choices = new LinkedHashMap<>();
    private String statusMessage = "";

    AtlasPrintLayout(PaperMenu menu, Player player) {
        this.menu = menu;
        this.player = player;
    }

    private void at(UIElement e, int x, int y, int w, int h) {
        root.addChild(
                e.layout(
                        l ->
                                l.positionType(TaffyPosition.ABSOLUTE)
                                        .left(x)
                                        .top(y)
                                        .width(w)
                                        .height(h)));
    }

    private void button(String name, int x, int w, Runnable action) {
        at(new Button().setText(name, false).setOnClick(e -> action.run()), x, 123, w, 16);
    }

    ModularUI build() {
        at(new ItemSlot(menu.slot(0)), 203, 188, 18, 18);
        at(new ItemSlot(menu.slot(1)), 273, 188, 18, 18);
        for (int i = 0; i < 36; i++) {
            int index = i < 27 ? i + 9 : i - 27;
            at(
                    new ItemSlot(
                            new net.minecraft.world.inventory.Slot(
                                    player.getInventory(), index, 0, 0)),
                    8 + 18 * (i % 9),
                    i < 27 ? 146 + i / 9 * 18 : 208,
                    18,
                    18);
        }
        if (player.level().isClientSide) {
            at(status, 8, 6, 302, 11);
            at(
                    new PaperMapView(() -> diagram, false).selection(() -> focus, this::pick),
                    7,
                    19,
                    300,
                    50);
            at(rows, 7, 71, 300, 50);
            button(
                    "全部选择",
                    7,
                    56,
                    () -> {
                        diagram.slots.values().forEach(chosen::set);
                        candidates = List.of();
                        dirty = true;
                    });
            button(
                    "撤销选择",
                    65,
                    56,
                    () -> {
                        chosen.clear();
                        candidates = List.of();
                        dirty = true;
                    });
            button(
                    "展开地图",
                    123,
                    56,
                    () ->
                            PaperMapView.open(
                                    () -> diagram,
                                    ids -> {
                                        pick(ids);
                                        net.minecraft.client.Minecraft.getInstance().popGuiLayer();
                                    }));
            button(
                    "全部图幅",
                    181,
                    56,
                    () -> {
                        candidates = List.of();
                        dirty = true;
                    });
            button(
                    "开始复印",
                    239,
                    68,
                    () -> {
                        if (!chosen.isEmpty())
                            PacketDistributor.sendToServer(
                                    new PaperPacket(
                                            player.containerMenu.containerId,
                                            "print",
                                            Base64.getEncoder()
                                                    .encodeToString(chosen.toByteArray())));
                    });
            at(
                    new Label()
                            .setText(
                                    Component.literal("空白路网图    →    成果")
                                            .withStyle(ChatFormatting.DARK_GRAY)),
                    188,
                    171,
                    122,
                    12);
            root.addEventListener(UIEvents.TICK, e -> refresh());
        }
        return ModularUI.of(
                UI.of(
                        root,
                        List.of(StylesheetManager.INSTANCE.getStylesheetSafe(StylesheetManager.MC)),
                        s -> Size.of(314, 238)),
                player);
    }

    private void pick(List<UUID> ids) {
        if (ids.size() == 1) {
            var slot = diagram.slots.get(ids.getFirst());
            if (slot != null) chosen.flip(slot);
            updateLabels();
            return;
        }
        candidates = ids.size() > 1 ? ids : List.of();
        dirty = true;
    }

    private void refresh() {
        if (version != PaperArchive.VIEW.version()) {
            version = PaperArchive.VIEW.version();
            var pages = AtlasPages.read(menu.owner);
            var items = AtlasPages.sheets(menu.owner);
            statusMessage = "";
            for (int page = 0; page < pages.size(); page++) {
                var content = pages.get(page);
                for (int i = 0; i < content.getSlots(); i++) {
                    var stack = content.getStackInSlot(i);
                    if (stack.isEmpty() || PaperArchive.get(stack) != null) continue;
                    var id = PaperArchive.id(stack);
                    String where = (page + 1) + " 页 " + (i + 1) + " 格";
                    statusMessage =
                            id == null || PaperArchive.VIEW.failed(id)
                                    ? where + " 档案缺失"
                                    : where + " 正在读取";
                }
            }
            var sheets =
                    items.stream()
                            .filter(s -> PaperArchive.get(s) != null)
                            .map(StationSheet::of)
                            .toList();
            diagram = PaperDiagram.of(sheets, null);
            diagram.index(pages);
            dirty = true;
        }
        if (!dirty) return;
        dirty = false;
        focus = null;
        rows.clearAllScrollViewChildren();
        choices.clear();
        diagram.origins.forEach(
                (id, title) -> {
                    if (!candidates.isEmpty() && !candidates.contains(id)) return;
                    var row = new Button().setOnClick(e -> pick(List.of(id)));
                    choices.put(id, row);
                    row.addEventListener(UIEvents.MOUSE_ENTER, e -> focus = id);
                    row.addEventListener(UIEvents.MOUSE_LEAVE, e -> focus = null);
                    row.layout(l -> l.widthPercent(100).height(16).flexShrink(0));
                    rows.addScrollViewChild(row);
                });
        updateLabels();
    }

    private void updateLabels() {
        status.setText(
                Component.literal(
                                "铁路路网图复印   已选 "
                                        + chosen.cardinality()
                                        + " / "
                                        + diagram.origins.size()
                                        + "   "
                                        + (candidates.isEmpty() ? statusMessage : "请选择重合处的图幅"))
                        .withStyle(ChatFormatting.DARK_GRAY));
        choices.forEach(
                (id, row) -> {
                    String text =
                            (chosen.get(diagram.slots.get(id)) ? "[√] " : "[  ] ")
                                    + diagram.origins.get(id);
                    String shortText =
                            net.minecraft.client.Minecraft.getInstance()
                                    .font
                                    .plainSubstrByWidth(text, 280);
                    row.setText(shortText, false);
                    if (!shortText.equals(text))
                        row.style(s -> s.tooltips(Component.literal(text)));
                });
    }
}
