package cn.kycraft.kuayue.interlocking.survey;

import static cn.kycraft.kuayue.interlocking.survey.StationSheet.*;

import com.lowdragmc.lowdraglib2.gui.texture.IGuiTexture;
import com.lowdragmc.lowdraglib2.gui.texture.Icons;
import com.lowdragmc.lowdraglib2.gui.ui.*;
import com.lowdragmc.lowdraglib2.gui.ui.data.Horizontal;
import com.lowdragmc.lowdraglib2.gui.ui.elements.*;
import com.lowdragmc.lowdraglib2.gui.ui.event.UIEvents;
import com.lowdragmc.lowdraglib2.gui.ui.style.StylesheetManager;
import com.lowdragmc.lowdraglib2.math.Size;

import dev.vfyjxf.taffy.style.TaffyPosition;

import net.minecraft.ChatFormatting;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.Slot;
import net.neoforged.neoforge.network.PacketDistributor;

import java.util.*;

final class PaperLayout {
    private static final int H = 236;
    private final int width;
    private final UIElement root = new UIElement().addClass("panel_bg");
    private final PaperMenu menu;
    private final Player player;
    private final Label title = new Label();
    private final UIElement warning = new UIElement();
    private boolean error;
    private final ScrollerView notes = new ScrollerView();
    private PaperDiagram diagram = new PaperDiagram();
    private UUID focus, located;
    private long lastView = -1;
    private final Button previous = new Button(), forward = new Button(), lineFilter = new Button();
    private final Label pageNumber = new Label();
    private boolean lastPage;
    private final List<ItemSlot> paperSlots = new ArrayList<>();
    private boolean fieldBuilt;
    private final Button resetRoute = new Button();
    private boolean restoreAutomatic;

    private PaperLayout(PaperMenu menu, Player player) {
        this.menu = menu;
        width = menu.kind == PaperMenu.Kind.ATLAS ? 282 : 226;
        root.layout(l -> l.width(width).height(H));
        this.player = player;
    }

    static ModularUI build(PaperMenu menu, Player player) {
        return new PaperLayout(menu, player).build();
    }

    private ModularUI build() {
        if (menu.kind == PaperMenu.Kind.PRINT) return new AtlasPrintLayout(menu, player).build();
        at(title, 7, 5, 192, 12);
        at(warning, width - 22, 4, 15, 13);
        warning.setDisplay(false);
        if (player.level().isClientSide) warning.style(s -> s.backgroundTexture(new WarningIcon()));
        if (menu.kind == PaperMenu.Kind.FIELD) {
            if (!player.level().isClientSide) buildField();
        } else if (menu.kind == PaperMenu.Kind.DESK) {
            caption("来源图", 16, 25);
            caption("纸", 73, 25);
            caption("成果", 137, 25);
            for (int i = 0; i < 3; i++) at(new ItemSlot(menu.slot(i)), 18 + 60 * i, 39, 18, 18);
            button("清空手中图", "clear", 7, 120, 75);
            button("封装副本", "seal", 85, 120, 59);
            button("修订稿", "revise", 147, 120, 60);
            button("复制", "copy", 7, 65, 48);
            button("合并底图", "merge", 59, 65, 70);
            button("转录标注", "marks", 133, 65, 74);
            at(notes, 7, 86, 211, 31);
        } else {
            boolean atlas = menu.kind == PaperMenu.Kind.ATLAS;
            if (player.level().isClientSide) {
                var graph = new PaperMapView(() -> diagram, false).selection(() -> focus, null);
                at(graph, 7, 19, width - 14, atlas ? 49 : 35);
                var expand =
                        PaperMapView.windowButton(
                                Icons.WINDOW_MAXIMIZE,
                                "全屏查看",
                                () ->
                                        PaperMapView.open(
                                                () -> diagram, atlas ? this::locate : null));
                at(expand, width - 24, 20, 16, 15);
            }
            if (atlas) {
                for (int i = 0; i < AtlasPages.SIZE; i++) {
                    var slot = new ItemSlot(menu.slot(i));
                    int index = i;
                    slot.addEventListener(
                            UIEvents.MOUSE_ENTER,
                            e -> {
                                var item = menu.slots.getItem(index);
                                if (!item.isEmpty() && PaperArchive.get(item) != null)
                                    focus = PaperArchive.get(item).sheet.id;
                            });
                    slot.addEventListener(UIEvents.MOUSE_LEAVE, e -> focus = null);
                    paperSlots.add(slot);
                    at(slot, 7 + 18 * (i % 9), 71 + 18 * (i / 9), 18, 18);
                }
                at(notes, 174, 71, width - 181, 54);
                previous.setId("previous_page");
                forward.setId("forward_page");
                previous.setText("<<", false).setOnClick(e -> send("prev", ""));
                forward.setOnClick(e -> send(lastPage ? "addPage" : "next", ""));
                at(previous, (width / 2) - 66, 127, 32, 15);
                pageNumber.textStyle(
                        t -> t.textShadow(false).textAlignHorizontal(Horizontal.CENTER));
                at(pageNumber, (width / 2) - 32, 130, 64, 11);
                at(forward, (width / 2) + 34, 127, 32, 15);
                lineFilter.setOnClick(e -> send("line", ""));
                at(lineFilter, width - 116, 3, 88, 14);
            } else {
                caption("线路卡", 10, 58);
                at(new ItemSlot(menu.slot(0)), 15, 72, 18, 18);
                at(notes, 56, 58, 158, 82);
            }
        }
        int bagX = (width - 9 * 18) / 2;
        caption("物品栏", bagX, 145);
        for (int i = 0; i < 36; i++) {
            int slot = i < 27 ? i + 9 : i - 27;
            int y = i < 27 ? 157 + (i / 9) * 18 : 215;
            at(
                    new ItemSlot(new Slot(player.getInventory(), slot, 0, 0)),
                    bagX + 18 * (i % 9),
                    y,
                    18,
                    18);
        }
        if (player.level().isClientSide) {
            refresh();
            root.addEventListener(UIEvents.TICK, e -> refresh());
        }
        return ModularUI.of(
                UI.of(
                        root,
                        List.of(StylesheetManager.INSTANCE.getStylesheetSafe(StylesheetManager.MC)),
                        s -> Size.of(width, H)),
                player);
    }

    private TextField input(String hint, String initial, int x, int y, int w) {
        var f = new TextField();
        f.textFieldStyle(s -> s.placeholder(Component.literal(hint)));
        f.setValue(initial, false);
        at(f, x, y, w, 16);
        return f;
    }

    private void applyButton(
            String label,
            String op,
            java.util.function.Supplier<String> value,
            int x,
            int y,
            int w) {
        at(new Button().setText(label, false).setOnClick(e -> send(op, value.get())), x, y, w, 16);
    }

    private FieldTarget fieldContext() {
        if (!player.level().isClientSide) return menu.target;
        var view = PaperArchive.get(menu.owner);
        return view == null ? null : view.field;
    }

    private void buildField() {
        var s = StationSheet.of(menu.owner);
        var context = fieldContext();
        if (context == null) return;
        var p = context.point();
        switch (s.mode()) {
            case SURVEY -> {
                caption("站名", 10, 25);
                var name = input("未命名车站", s.document.name, 65, 23, 145);
                caption("车站码", 10, 47);
                var code = input("选填 · 2–8 位 A–Z / 0–9", s.code(), 65, 45, 145);
                applyButton(
                        "完成",
                        "station",
                        () -> name.getValue() + "\n" + code.getValue(),
                        142,
                        68,
                        68);
                if (SurveyPaper.isSheet(player.getOffhandItem()))
                    button("记下对站", "declare", 10, 68, 65);
                if (s.allMarks().stream().anyMatch(m -> m.pending)) {
                    var m = input("待重绑名称或编号", "", 10, 89, 105);
                    applyButton("重绑", "REBIND", m::getValue, 120, 89, 50);
                }
            }
            case TRACK -> caption("请用手持文件工具栏编辑股道", 10, 27);
            case MILEAGE -> {
                caption("公里标", 10, 26);
                var km = input("K3+123", "", 65, 22, 141);
                applyButton("标定", "MILEAGE", km::getValue, 10, 48, 51);
                button("记为站中心", "CENTRE", 70, 48, 89);
                button("取基准断面", "BASE", 10, 71, 90);
                button("对应基准断面", "PAIR", 110, 71, 96);
            }
            case ROUTE -> caption("请用手持文件工具栏选择正线", 10, 27);
        }
        at(notes, 8, 109, 209, 34);
    }

    private void send(String op, String value) {
        if (player.level().isClientSide && value != null && value.length() <= 80)
            PacketDistributor.sendToServer(
                    new PaperPacket(player.containerMenu.containerId, op, value));
    }

    private void button(String label, String op, int x, int y, int w) {
        at(new Button().setText(label, false).setOnClick(e -> send(op, "")), x, y, w, 15);
    }

    private void caption(String text, int x, int y) {
        var l = new Label();
        l.setText(Component.literal(text).withStyle(ChatFormatting.DARK_GRAY));
        l.textStyle(s -> s.textShadow(false));
        at(l, x, y, 110, 11);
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

    private void note(String value, boolean error) {
        var l = new Label();
        l.setText(
                Component.literal(value)
                        .withStyle(error ? ChatFormatting.RED : ChatFormatting.WHITE));
        l.layout(s -> s.minHeight(11));
        notes.addScrollViewChild(l);
    }

    private void refresh() {
        var stack = player.getMainHandItem();
        long version = PaperArchive.VIEW.version();
        if (lastView == version) return;
        lastView = version;
        var id = PaperArchive.id(stack);
        if (id != null && PaperArchive.VIEW.get(id) == null) {
            unavailable(id);
            return;
        }
        if (menu.kind == PaperMenu.Kind.FIELD && fieldContext() == null) return;
        if (menu.kind == PaperMenu.Kind.FIELD && !fieldBuilt) {
            buildField();
            fieldBuilt = true;
        }
        var s = StationSheet.of(stack);
        if (menu.kind != PaperMenu.Kind.ATLAS) notes.clearAllScrollViewChildren();
        title.setText(
                Component.literal(
                                menu.kind == PaperMenu.Kind.DESK
                                        ? "制图台"
                                        : stack.getHoverName().getString())
                        .withStyle(ChatFormatting.DARK_GRAY));
        title.textStyle(t -> t.textShadow(false));
        if (menu.kind == PaperMenu.Kind.DESK) {
            note(s.document.sealed ? "已封装 · 加纸复制或创建修订稿" : "工作图 · 加纸封装副本，原图继续跟随现场", false);
            note("合并和转录另需来源图。只使用已保存的内容。", false);
            return;
        }
        if (menu.kind == PaperMenu.Kind.FIELD) {
            title.setText(Component.literal(s.mode().title).withStyle(ChatFormatting.DARK_GRAY));
            if (s.mode() == Mode.ROUTE) {
                restoreAutomatic = s.canRestoreAutomatic();
                resetRoute.setText(restoreAutomatic ? "恢复自动" : "撤预览", false);
            }
            if (s.mode() == Mode.SURVEY)
                for (var mark : s.allMarks())
                    if (mark.pending)
                        note(
                                "待重绑 "
                                        + mark.name
                                        + " #"
                                        + (mark.id == null ? "未编号" : PaperNetwork.shortId(mark.id)),
                                true);
            if (s.mode() == Mode.MILEAGE && s.visit(false) != null)
                note(s.mileageText(s.visit(false), fieldContext().point()), false);
            return;
        }
        if (menu.kind == PaperMenu.Kind.ATLAS) {
            var pages = AtlasPages.read(stack);
            int pageCount = AtlasPages.count(s, pages);
            int page = Math.clamp(s.document.selection.page, 0, pageCount - 1);
            pageNumber.setText(
                    Component.literal("第 " + (page + 1) + " 页")
                            .withStyle(ChatFormatting.DARK_GRAY));
            previous.setActive(page > 0);
            lastPage = page + 1 == pageCount;
            forward.setText(lastPage ? "+" : ">>", false);
            forward.setActive(!lastPage || pageCount < AtlasPages.LIMIT);
            var filter = s.document.selection.filter;
            var items =
                    pages.stream()
                            .flatMap(
                                    net.minecraft.world.item.component.ItemContainerContents
                                            ::nonEmptyStream)
                            .toList();
            for (var item : items) {
                var child = PaperArchive.id(item);
                if (child != null
                        && PaperArchive.VIEW.get(child) == null
                        && !PaperArchive.VIEW.failed(child)) {
                    unavailable(child);
                    return;
                }
            }
            var network = menu.network(items);
            var selectedLine = network.lines.containsKey(filter) ? filter : null;
            var sheets =
                    items.stream()
                            .filter(SurveyPaper::isSheet)
                            .map(StationSheet::of)
                            .filter(
                                    p ->
                                            selectedLine == null
                                                    || network.routes(p).stream()
                                                            .anyMatch(
                                                                    r ->
                                                                            selectedLine.equals(
                                                                                    r.service
                                                                                            .line()))
                                                    || p.document.lines.stream()
                                                            .anyMatch(
                                                                    l ->
                                                                            selectedLine.equals(
                                                                                    l.id())))
                            .toList();
            diagram = PaperDiagram.of(sheets, network, selectedLine);
            diagram.index(pages);
            focus = null;
            lineFilter.setDisplay(network.lines.size() > 1);
            lineFilter.setText(network.lines.getOrDefault(selectedLine, "全部线路"), false);
            setWarning(network);
            updateSlots(network, page < pages.size() ? pages.get(page) : null);
            notes.clearAllScrollViewChildren();
            sheets.stream().filter(StationSheet::isStation).forEach(p -> note(p.name(), false));
        } else {
            diagram = PaperDiagram.of(List.of(s), null);
            setWarning(new PaperNetwork(List.of(stack)));
            for (var line : s.document.lines) {
                String prefix =
                        s.document.selection.line != null
                                        && s.document.selection.line.equals(line.id())
                                ? "▶ "
                                : "";
                choice(prefix + line.name(), "selectLine", line.id().toString());
            }

        }
    }

    private void choice(String label, String op, String arg) {
        var b = new Button().setText(label, false).setOnClick(e -> send(op, arg));
        b.layout(l -> l.height(15));
        notes.addScrollViewChild(b);
    }

    private void unavailable(UUID id) {
        boolean failed = PaperArchive.VIEW.failed(id);
        String message = failed ? "图纸档案无法读取 · " + id : "正在读取图纸…";
        diagram = new PaperDiagram();
        title.setText(Component.literal(message));
        notes.clearAllScrollViewChildren();
        note(message, failed);
        updateSlots(null, null);
        error = failed;
        warning.setDisplay(failed);
        warning.style(s -> s.tooltips(Component.literal(message)));
    }

    private void locate(List<UUID> matches) {
        if (matches.size() != 1) return;
        UUID id = matches.getFirst();
        var index = diagram.slots.get(id);
        if (index == null) return;
        located = id;
        net.minecraft.client.Minecraft.getInstance().popGuiLayer();
        int page = index / AtlasPages.SIZE;
        var pages = AtlasPages.read(menu.owner);
        if (page == StationSheet.of(menu.owner).document.selection.page) {
            if (page < pages.size()) updateSlots(menu.network, pages.get(page));
        } else send("locate", Integer.toString(page));
    }

    private void updateSlots(
            PaperNetwork net, net.minecraft.world.item.component.ItemContainerContents page) {
        for (int i = 0; i < paperSlots.size(); i++) {
            var id =
                    page == null || i >= page.getSlots()
                            ? null
                            : PaperArchive.id(page.getStackInSlot(i));
            var errors =
                    net == null ? Set.<String>of() : net.sheetErrors.getOrDefault(id, Set.of());
            var gaps = net == null ? Set.<String>of() : net.sheetGaps.getOrDefault(id, Set.of());
            var tips = new ArrayList<Component>();
            if (id != null && PaperArchive.VIEW.get(id) != null)
                tips.add(
                        Component.literal(PaperDiagram.describe(PaperArchive.VIEW.get(id).sheet))
                                .withStyle(ChatFormatting.AQUA));
            errors.forEach(t -> tips.add(Component.literal(t).withStyle(ChatFormatting.RED)));
            gaps.forEach(t -> tips.add(Component.literal(t).withStyle(ChatFormatting.YELLOW)));
            boolean match =
                    located != null
                            && id != null
                            && PaperArchive.VIEW.get(id) != null
                            && located.equals(PaperArchive.VIEW.get(id).sheet.id);
            IGuiTexture bg =
                    match
                            ? new com.lowdragmc.lowdraglib2.gui.texture.GuiTextureGroup(
                                    ItemSlot.ITEM_SLOT_TEXTURE,
                                    new com.lowdragmc.lowdraglib2.gui.texture.ColorRectTexture(
                                            0x995bd2eb))
                            : errors.isEmpty() && gaps.isEmpty()
                                    ? ItemSlot.ITEM_SLOT_TEXTURE
                                    : new com.lowdragmc.lowdraglib2.gui.texture.GuiTextureGroup(
                                            ItemSlot.ITEM_SLOT_TEXTURE,
                                            new com.lowdragmc.lowdraglib2.gui.texture
                                                    .ColorRectTexture(
                                                    errors.isEmpty() ? 0x88f4ca53 : 0x88ff9999));
            paperSlots
                    .get(i)
                    .style(st -> st.backgroundTexture(bg).tooltips(tips.toArray(Component[]::new)));
        }
    }

    private void setWarning(PaperNetwork net) {
        var lines = new ArrayList<Component>();
        error = !net.conflicts.isEmpty();
        for (var conflict : net.conflicts)
            lines.add(Component.literal(conflict).withStyle(ChatFormatting.RED));
        for (var gap : net.gaps) lines.add(Component.literal(gap).withStyle(ChatFormatting.YELLOW));
        if (net.missingMileage) {
            lines.add(Component.translatable("kuayue.survey.mileage_warning"));
            var stations =
                    net.uncalibrated.values().stream()
                            .sorted(
                                    Comparator.comparing(StationSheet::name)
                                            .thenComparing(StationSheet::id))
                            .toList();
            if (stations.isEmpty()) lines.add(Component.literal(" - 此段尚未标记车站"));
            for (var station : stations) {
                String name = station.name();
                if (!station.document.name.isBlank() && !name.endsWith("站")) name += " 站";
                if (stations.stream().filter(s -> s.name().equals(station.name())).count() > 1)
                    name += " #" + station.generatedCode();
                lines.add(Component.literal(" - " + name));
            }
        }
        warning.setDisplay(!lines.isEmpty());
        warning.style(s -> s.tooltips(lines.toArray(Component[]::new)));
    }

    private final class WarningIcon implements IGuiTexture {
        @Override
        public void draw(
                GuiGraphics g, float mx, float my, float x, float y, float w, float h, float tick) {
            int cx = (int) x + 7, top = (int) y + 1;
            for (int row = 0; row < 11; row++) {
                int half = (row + 1) / 2;
                g.fill(
                        cx - half,
                        top + row,
                        cx + half + 1,
                        top + row + 1,
                        error ? 0xffb83122 : 0xffffc335);
            }
            g.fill(cx, top + 3, cx + 1, top + 7, 0xff33220b);
            g.fill(cx, top + 8, cx + 1, top + 9, 0xff33220b);
        }
    }
}
