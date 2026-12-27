package cn.kycraft.kuayue.interlocking.survey;

import static cn.kycraft.kuayue.interlocking.survey.StationSheet.*;

import cn.kycraft.kuayue.spi.ui.ClientUiHooks;

import com.lowdragmc.lowdraglib2.gui.factory.PlayerUIMenuType;
import com.lowdragmc.lowdraglib2.gui.holder.ModularUIContainerMenu;
import com.lowdragmc.lowdraglib2.gui.ui.ModularUI;
import com.lowdragmc.lowdraglib2.gui.ui.UI;
import com.lowdragmc.lowdraglib2.gui.ui.UIElement;
import com.lowdragmc.lowdraglib2.gui.ui.elements.ItemSlot;
import com.lowdragmc.lowdraglib2.math.Size;
import com.simibubi.create.Create;

import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.SimpleContainer;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.component.ItemContainerContents;
import net.neoforged.neoforge.event.entity.player.PlayerContainerEvent;



import java.util.*;

public final class PaperMenu implements PlayerUIMenuType.PlayerUIHolder {
    public static final ResourceLocation PLAN = ResourceLocation.parse("kuayue:station_plan"),
            FIELD = ResourceLocation.parse("kuayue:survey_field"),
            ATLAS = ResourceLocation.parse("kuayue:railway_atlas"),
            PRINT = ResourceLocation.parse("kuayue:atlas_print"),
            DESK = ResourceLocation.parse("kuayue:survey_cartography");

    enum Kind {
        PLAN,
        ATLAS,
        DESK,
        PRINT,
        FIELD
    }

    final Kind kind;
    final ItemStack owner;
    final SimpleContainer slots;
    FieldTarget target;

    static void openField(ServerPlayer player, FieldTarget target) {
        var field = new PaperMenu(player, Kind.FIELD);
        field.target = target;
        player.openMenu(
                new net.minecraft.world.SimpleMenuProvider(
                        (id, inventory, p) ->
                                new ModularUIContainerMenu(
                                        com.lowdragmc.lowdraglib2.gui.factory.LDMenuTypes.PLAYER_UI
                                                .get(),
                                        id,
                                        inventory,
                                        field),
                        Component.translatable(FIELD.toLanguageKey())),
                buf -> buf.writeResourceLocation(FIELD));
    }

    private final int selected;
    private boolean loading;
    private int page;

    public static void register() {
        PlayerUIMenuType.register(FIELD, p -> new PaperMenu(p, Kind.FIELD));
        PlayerUIMenuType.register(PLAN, p -> new PaperMenu(p, Kind.PLAN));
        PlayerUIMenuType.register(ATLAS, p -> new PaperMenu(p, Kind.ATLAS));
        PlayerUIMenuType.register(PRINT, p -> new PaperMenu(p, Kind.PRINT));
        PlayerUIMenuType.register(DESK, p -> new PaperMenu(p, Kind.DESK));
    }

    PaperMenu(Player player, Kind kind) {
        this.kind = kind;
        if (player.level().isClientSide) {
            PaperArchive.VIEW.clear();
            StockPreviewTransport.VIEW.clear();
        }
        owner = player.getMainHandItem();
        selected = player.getInventory().selected;
        slots =
                new SimpleContainer(
                        kind == Kind.ATLAS
                                ? AtlasPages.SIZE
                                : kind == Kind.DESK
                                        ? 3
                                        : kind == Kind.PRINT ? 2 : kind == Kind.PLAN ? 1 : 0);
        if (kind == Kind.ATLAS) loadPage(StationSheet.of(owner).document.selection.page);
        slots.addListener(
                c -> {
                    if (loading || player.level().isClientSide || !isStillValid(player)) return;
                    observed = -1;
                    if (kind == Kind.ATLAS) {
                        var items = new ArrayList<ItemStack>(AtlasPages.SIZE);
                        for (int i = 0; i < AtlasPages.SIZE; i++) items.add(slots.getItem(i));
                        AtlasPages.store(owner, page, items);
                    } else if (kind == Kind.PLAN) {
                        var sheet = StationSheet.of(owner);
                        if (!sheet.document.sealed && sheet.register(slots.getItem(0))) {
                            resume(player, sheet);
                            sheet.save(owner);
                        }
                    }
                });
    }

    PaperNetwork network;
    private List<PaperArchive.Document> networkInputs = List.of();

    PaperNetwork network(List<ItemStack> items) {
        var inputs = items.stream().filter(SurveyPaper::isSheet).map(PaperArchive::get).toList();
        if (network == null || !inputs.equals(networkInputs)) {
            network = new PaperNetwork(items);
            networkInputs = inputs;
        }
        return network;
    }

    private final Map<UUID, Long> sent = new HashMap<>();
    private long observed = -1;

    private void sendView(ServerPlayer player, ItemStack item) {
        var id = PaperArchive.id(item);
        if (id == null || !(item.getItem() instanceof SurveyPaper)) return;
        var doc = PaperArchive.get(item);
        long version = doc == null ? -1 : doc.revision;
        if (Objects.equals(sent.put(id, version), version)) return;
        PaperArchive.send(
                player,
                player.containerMenu.containerId,
                id,
                doc,
                kind == Kind.FIELD && item == owner ? target : null);
    }

    public static void sync(net.neoforged.neoforge.event.tick.PlayerTickEvent.Post event) {
        if (!(event.getEntity() instanceof ServerPlayer player)) return;
        StockSurvey.sync(player);
        if (!(player.containerMenu instanceof ModularUIContainerMenu ui)
                || !(ui.uiHolder instanceof PaperMenu menu)
                || !menu.isStillValid(player)
                || menu.observed == PaperArchive.edits) return;
        menu.sendView(player, menu.owner);
        for (var child : AtlasPages.sheets(menu.owner)) menu.sendView(player, child);
        for (int i = 0; i < menu.slots.getContainerSize(); i++)
            menu.sendView(player, menu.slots.getItem(i));
        menu.observed = PaperArchive.edits;
    }

    private void loadPage(int value) {
        var pages = AtlasPages.read(owner);
        page = Math.clamp(value, 0, AtlasPages.count(StationSheet.of(owner), pages) - 1);
        var content = page < pages.size() ? pages.get(page) : ItemContainerContents.EMPTY;
        loading = true;
        for (int i = 0; i < AtlasPages.SIZE; i++)
            slots.setItem(
                    i, i < content.getSlots() ? content.getStackInSlot(i).copy() : ItemStack.EMPTY);
        loading = false;
    }

    @Override
    public boolean isStillValid(Player p) {
        return p.getInventory().selected == selected && p.getMainHandItem() == owner;
    }

    Slot slot(int i) {
        return new Slot(slots, i, 0, 0) {
            @Override
            public boolean mayPlace(ItemStack stack) {
                if (stack == owner) return false;
                return switch (kind) {
                    case ATLAS -> SurveyPaper.isSheet(stack);
                    case PLAN -> LineApproval.isIssued(stack);
                    case FIELD -> false;
                    case PRINT ->
                            i == 0
                                    && stack.is(
                                            cn.kycraft.kuayue.interlocking.signal.SignalModule
                                                    .RAILWAY_ATLAS
                                                    .getEntry())
                                    && PaperArchive.id(stack) == null;
                    case DESK ->
                            i == 0 ? SurveyPaper.isSheet(stack) : i == 1 && stack.is(Items.PAPER);
                };
            }

            @Override
            public int getMaxStackSize() {
                return 1;
            }
        };
    }

    @Override
    public ModularUI createUI(Player p) {
        return ClientUiHooks.create(this, p, () -> buildServerUI(p));
    }

    private ModularUI buildServerUI(Player p) {
        int width = kind == Kind.PRINT ? 314 : kind == Kind.ATLAS ? 282 : 226;
        int height = kind == Kind.PRINT ? 238 : 236;
        var root = new UIElement().layout(l -> l.width(width).height(height));
        for (int i = 0; i < slots.getContainerSize(); i++) {
            root.addChild(new ItemSlot(slot(i)));
        }
        for (int i = 0; i < 36; i++) {
            int slotIndex = i < 27 ? i + 9 : i - 27;
            root.addChild(new ItemSlot(new Slot(p.getInventory(), slotIndex, 0, 0)));
        }
        return ModularUI.of(UI.of(root, List.of(), s -> Size.of(width, height)), p);
    }

    public static void close(PlayerContainerEvent.Close e) {
        if (!(e.getEntity() instanceof ServerPlayer p)
                || !(e.getContainer() instanceof ModularUIContainerMenu m)
                || !(m.uiHolder instanceof PaperMenu doc)
                || doc.kind == Kind.ATLAS) return;
        for (int i = 0; i < doc.slots.getContainerSize(); i++) {
            var item = doc.slots.removeItemNoUpdate(i);
            if (!item.isEmpty()) {
                if (p.isAlive() && !p.hasDisconnected())
                    p.getInventory().placeItemBackInInventory(item);
                else p.drop(item, false);
            }
        }
    }

    void action(ServerPlayer player, String action, String arg) {
        var sheet = StationSheet.of(owner);
        String message = "";
        if (!isStillValid(player)) return;
        if (kind == Kind.PRINT) {
            if (!action.equals("print")
                    || !slot(0).mayPlace(slots.getItem(0))
                    || !slots.getItem(1).isEmpty()
                    || !owner.is(
                            cn.kycraft.kuayue.interlocking.signal.SignalModule.RAILWAY_ATLAS
                                    .getEntry())) return;
            try {
                var chosen = BitSet.valueOf(Base64.getDecoder().decode(arg));
                var output = PaperArchive.print(owner, chosen);
                slots.removeItem(0, 1);
                slots.setItem(1, output);
            } catch (IllegalArgumentException e) {
                player.displayClientMessage(Component.literal(e.getMessage()), true);
            }
            return;
        }
        if (arg.length() > 80) return;
        if (sheet.document.sealed && (kind != Kind.DESK || !Set.of("copy", "revise").contains(action))) {
            player.displayClientMessage(Component.literal("原图已封装，请先创建修订稿"), true);
            return;
        }
        if (kind == Kind.DESK && action.equals("clear") && sheet.measured()) {
            StockSurvey.stop(player);
            owner.remove(cn.kycraft.lattice.core.saved.SavedSystem.ITEM_SAVE_ID.getEntry());
            player.closeContainer();
            player.inventoryMenu.broadcastChanges();
            player.displayClientMessage(Component.literal("已清空手中图纸，原档案已保留"), true);
            return;
        }
        if (kind == Kind.FIELD) {
            try {
                message = field(player, sheet, action, arg);
                sheet.save(owner);
            } catch (IllegalArgumentException ex) {
                message = ex.getMessage();
            }
            if (message != null && !message.isBlank())
                player.displayClientMessage(Component.literal(message), true);
            return;
        }
        if (kind == Kind.DESK) {
            if (!Set.of("merge", "marks", "copy", "seal", "revise").contains(action)
                    || !slots.getItem(1).is(Items.PAPER)
                    || !slots.getItem(2).isEmpty()) return;
            ItemStack output;
            if (action.equals("seal") || action.equals("revise")) {
                boolean seal = action.equals("seal");
                if (!sheet.measured() || seal == sheet.document.sealed) return;
                var doc = PaperArchive.get(owner);
                try {
                    if (seal) SurveyCapture.refresh(doc);
                    var result = seal ? doc.sheet.freeze() : doc.sheet.copyForRevision();
                    output = owner.copyWithCount(1);
                    output.remove(cn.kycraft.lattice.core.saved.SavedSystem.ITEM_SAVE_ID.getEntry());
                    PaperArchive.store(output, result);
                    if (StockSurvey.active(player, owner))
                        player.displayClientMessage(Component.literal("只封装已保存的资料，草稿保留在原图"), true);
                } catch (IllegalArgumentException ex) {
                    player.displayClientMessage(Component.literal(ex.getMessage()), true);
                    return;
                }
            } else if (!action.equals("copy")) {
                if (!SurveyPaper.isSheet(slots.getItem(0))
                        || !SurveyPaper.available(player, slots.getItem(0))) return;
                try {
                    var incoming = StationSheet.of(slots.getItem(0));
                    var merged = SheetMerge.merge(sheet, incoming, action.equals("merge"));
                    output = owner.copyWithCount(1);
                    output.remove(cn.kycraft.lattice.core.saved.SavedSystem.ITEM_SAVE_ID.getEntry());
                    merged.save(output);
                    String warning = SheetMerge.mismatch(sheet, incoming);
                    if (!warning.isEmpty())
                        player.displayClientMessage(Component.literal(warning), true);
                } catch (IllegalArgumentException ex) {
                    player.displayClientMessage(Component.literal(ex.getMessage()), true);
                    return;
                }
            } else {
                output = PaperArchive.copy(owner);
            }
            slots.removeItem(1, 1);
            slots.setItem(2, output);
            return;
        }
        if (kind == Kind.ATLAS) {
            if (action.equals("next")
                    || action.equals("prev")
                    || action.equals("addPage")
                    || action.equals("locate")) {
                int count = AtlasPages.count(sheet, AtlasPages.read(owner));
                int next = page + (action.equals("prev") ? -1 : 1);
                if (action.equals("locate")) {
                    if (!arg.matches("[0-9]{1,3}")) return;
                    next = Integer.parseInt(arg);
                }
                if (action.equals("addPage")) {
                    if (next != count || count == AtlasPages.LIMIT) return;
                    sheet.pageCount(count + 1);
                } else if (next < 0 || next >= count) return;
                sheet.page(next);
                sheet.save(owner);
                loadPage(next);
                return;
            } else if (action.equals("line")) {
                var lines = new TreeSet<UUID>();
                for (var item : AtlasPages.sheets(owner)) {
                    var doc = PaperArchive.get(item);
                    if (doc != null) for (var line : doc.sheet.lines) lines.add(line.id());
                }
                sheet.cycleFilter(List.copyOf(lines));
            } else return;
        } else if (action.equals("selectLine")) {
            var selected =
                    sheet.document.lines.stream()
                            .filter(l -> l.id().toString().equals(arg))
                            .findFirst();
            if (selected.isEmpty()) return;
            sheet.activate(selected.get().id());
            resume(player, sheet);

        } else return;
        sheet.save(owner);
        if (!message.isBlank()) player.displayClientMessage(Component.literal(message), true);
    }

    static void resume(Player player, StationSheet sheet) {
        sheet.restoreChoice(PlayerRoutePreferences.read(player, sheet.document.selection.line));
    }

    static void remember(Player player, StationSheet sheet) {
        var service = sheet.selectedService();
        if (service != null) PlayerRoutePreferences.write(player, service);
    }

    private String field(ServerPlayer player, StationSheet sheet, String op, String arg) {

        if (StockSurvey.active(player, owner)) return "请先完成或取消当前手持草稿";
        if (target == null || target.reference() == null || target.mode() != sheet.mode())
            return "";
        var point = target.point();
        if (!sheet.document.dimension.equals(player.level().dimension().location().toString()))
            return "测点不在当前维度";
        com.simibubi.create.content.trains.signal.TrackEdgePoint device = null;
        com.simibubi.create.content.trains.graph.TrackGraphLocation loc;
        if (target.mast() != null) {
            var pos = target.mast();
            var level = player.serverLevel();
            if (!player.canInteractWithBlock(pos, 0)
                    || !level.hasChunkAt(pos)
                    || !level.mayInteract(player, pos)) return "机柱已经离开操作范围";
            if (!(level.getBlockEntity(pos)
                    instanceof com.simibubi.create.foundation.blockEntity.SmartBlockEntity be))
                return "机柱已变动，请重新点选";
            var binding =
                    be.getBehaviour(
                            com.simibubi.create.content.trains.track.TrackTargetingBehaviour.TYPE);
            if (binding == null
                    || !level.hasChunkAt(binding.getGlobalPosition())
                    || !binding.hasValidTrack()) return "机柱已变动，请重新点选";
            loc = binding.determineGraphLocation();
            device = binding.getEdgePoint();
            if (device == null || !device.getType().getId().toString().equals(target.kind()))
                return "机柱已变动，请重新点选";
        } else {
            if (point.xyz().distanceTo(player.getEyePosition()) > player.blockInteractionRange())
                return "测点已经离开操作范围";
            var ref = target.reference();
            loc =
                    Create.RAILWAYS.trackNetworks.values().stream()
                            .map(ref::resolve)
                            .filter(Objects::nonNull)
                            .findFirst()
                            .orElse(null);
        }
        if (loc == null || !PaperNetwork.matches(CreateSurveyRails.point(loc), target.point()))
            return "现场钢轨已变动，请重新点轨";
        sheet.selectVisitAt(point);
        if (sheet.mode() == Mode.SURVEY && op.equals("station")) {
            var parts = arg.split("\n", -1);
            if (parts.length != 2 || parts[0].length() > 60) return "请校对站名与车站码";
            sheet.station(parts[0], parts[1]);
            return sheet.name();
        }
        if (sheet.mode() == Mode.SURVEY && op.equals("declare")) {
            var other = player.getOffhandItem();
            if (!sheet.isStation()
                    || !(device instanceof cn.kycraft.kuayue.interlocking.signal.entry.StationEntry)
                    || !SurveyPaper.isSheet(other)
                    || !StationSheet.of(other).isStation()) return "副手请持对站图，点击进站机";
            return sheet.declare(StationSheet.of(other), point);
        }
        if (sheet.mode() == Mode.ROUTE) {
            if (sheet.document.selection.line == null) return "请先在平面图中放入正式线路卡";
            if (op.equals("routeChoice")) {
                var dir = RouteService.Direction.parse(arg);
                if (dir == null) return "";
                sheet.direction(dir);
                remember(player, sheet);
                return "已选线路径路";
            }
            if (op.equals("next") || op.equals("prev")) {
                sheet.passage(op.equals("next") ? 1 : -1);
                remember(player, sheet);
                return "第 " + (sheet.document.selection.pass + 1) + " 次经过";
            }
            if (op.equals("automatic")) return sheet.restoreAutomatic();
            if (op.equals("cancel")) return sheet.cancelPreview();
            if (op.equals("removeVia")) return sheet.removeVia(point);
        }
        if (sheet.mode() == Mode.TRACK && op.equals("oneway")) {
            return "股道保存已测路径，方向由信号及所选径路解释";
        }
        if (sheet.mode() == Mode.TRACK && op.equals("continueStock"))
            return sheet.continueStock(point, arg);
        if (sheet.mode() == Mode.TRACK && op.equals("renameTrack"))
            return sheet.renameTrack(point, arg);
        if (sheet.mode() == Mode.TRACK && op.equals("removeTrack"))
            return sheet.removeTrack(point, arg);
        Mark mark;
        try {
            mark = Mark.valueOf(op);
        } catch (IllegalArgumentException e) {
            return "";
        }
        boolean permitted =
                switch (sheet.mode()) {
                    case TRACK -> mark == Mark.TRACK || mark == Mark.EXTEND;
                    case ROUTE ->
                            Set.of(Mark.START, Mark.END, Mark.VIA, Mark.TURNBACK).contains(mark);
                    case MILEAGE ->
                            Set.of(Mark.CENTRE, Mark.MILEAGE, Mark.BASE, Mark.PAIR).contains(mark);
                    case SURVEY -> mark == Mark.REBIND;
                };
        if (!permitted) return "";
        return sheet.field(mark, loc, device, arg, player.getLookAngle());
    }
}
