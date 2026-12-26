package cn.kycraft.kuayue.driving;

import cn.kycraft.kuayue.interlocking.signal.passing.PassingSignalBlockEntity;
import cn.kycraft.kuayue.interlocking.signal.turnout.*;

import com.lowdragmc.lowdraglib2.gui.factory.*;
import com.lowdragmc.lowdraglib2.gui.holder.ModularUIContainerMenu;
import com.lowdragmc.lowdraglib2.gui.ui.*;
import com.lowdragmc.lowdraglib2.math.Size;

import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.SimpleMenuProvider;
import net.minecraft.world.entity.player.Player;
import net.neoforged.neoforge.event.tick.PlayerTickEvent;

import java.util.*;

/** Explicit command test entry for real physical devices. */
public final class EquipmentMenu implements PlayerUIMenuType.PlayerUIHolder {
    public static final ResourceLocation ID = ResourceLocation.parse("kuayue:equipment_panel");
    private final Player owner;
    private BlockPos pos;
    private MenuInstallation installation;
    private int entity = -1;
    public EquipmentPackets.State view = EquipmentPackets.State.empty();
    private String result = "";
    private final cn.kycraft.lattice.core.ui.SharedAttachment.RecentRequests requests =
            new cn.kycraft.lattice.core.ui.SharedAttachment.RecentRequests();

    private EquipmentMenu(Player player) {
        owner = player;
    }

    public static void register() {
        PlayerUIMenuType.register(ID, EquipmentMenu::new);
    }

    public static void open(ServerPlayer player, BlockPos pos) {
        open(player, pos, -1);
    }

    public static void open(ServerPlayer player, BlockPos pos, int entity) {
        var holder = new EquipmentMenu(player);
        holder.pos = pos.immutable();
        holder.entity = entity;
        holder.installation = MenuInstallation.capture(player, pos, entity);
        if (!holder.isStillValid(player)) return;
        player.openMenu(
                new SimpleMenuProvider(
                        (id, inv, p) ->
                                new ModularUIContainerMenu(
                                        LDMenuTypes.PLAYER_UI.get(), id, inv, holder),
                        Component.literal("设备面板")),
                b -> b.writeResourceLocation(ID));
    }

    private net.minecraft.world.level.block.entity.BlockEntity equipment() {
        return entity < 0 ? owner.level().getBlockEntity(pos) : null;
    }

    private DeviceAccess devices() {
        return DeviceAccess.find(owner, pos, entity);
    }

    @Override
    public boolean isStillValid(Player player) {
        if (player.level().isClientSide) return true;
        if (installation == null || !installation.current(player, pos, entity)) return false;
        if (player != owner || !player.isAlive() || pos == null) return false;
        net.minecraft.world.phys.Vec3 target;
        if (entity < 0) {
            if (!player.level().hasChunkAt(pos)) return false;
            target = pos.getCenter();
            var physical = player.level().getBlockEntity(pos);
            var external =
                    physical == null
                            ? null
                            : cn.kycraft.lattice.create.compat.drive.ExternalTrainCarriers
                                    .ownership(physical);
            if (external != null)
                for (var carrier :
                        cn.kycraft.lattice.create.compat.drive.ExternalTrainCarriers.carriers(
                                external.getFirst()))
                    if (carrier.location(BlockPos.ZERO)
                            .carriageId()
                            .equals(external.getSecond().carriageId()))
                        target = carrier.worldPosition(pos);
        } else if (player.level().getEntity(entity)
                        instanceof
                        com.simibubi.create.content.trains.entity.CarriageContraptionEntity carriage
                && !carriage.isRemoved()) target = carriage.toGlobalVector(pos.getCenter(), 1);
        else return false;
        if (player.distanceToSqr(target) > 64) return false;
        var be = equipment();
        return devices() != null
                || be instanceof LogicalTurnoutBlockEntity
                || be instanceof PassingSignalBlockEntity;
    }

    private cn.kycraft.lattice.structure.Pair<
                    cn.kycraft.lattice.create.content.train.device.TrainDeviceManager,
                    cn.kycraft.lattice.create.content.train.device.TrainDeviceLocation>
            equipmentContext() {
        if (entity < 0) {
            var be = owner.level().getBlockEntity(pos);
            return be == null
                    ? null
                    : cn.kycraft.lattice.create.compat.drive.ExternalTrainCarriers.ownership(be);
        }
        if (owner.level().getEntity(entity)
                instanceof
                com.simibubi.create.content.trains.entity.CarriageContraptionEntity carriage)
            return cn.kycraft.lattice.create.content.train.device.TrainDeviceManager.getManager(
                    carriage, pos);
        return null;
    }

    static boolean matches(DeviceInventory inventory, int slot, UUID expected) {
        if (slot < 0 || slot >= inventory.size() || inventory.origin(slot) != slot) return false;
        return Objects.equals(expected, inventory.entries().stream()
                .filter(item -> item.slot() == slot).map(DeviceInventory.Entry::id).findFirst().orElse(null));
    }

    public void action(String action, int slot, UUID expected, long request) {
        if (!requests.add(request)
                || !(owner instanceof ServerPlayer player)
                || !isStillValid(player)) return;
        if (!player.mayBuild()) {
            result = "无操作权限";
            return;
        }
        var be = equipment();
        try {
            if (action.equals("slot") || action.equals("operate")) {
                var access = devices();
                if (access == null) return;
                if (!matches(access.inventory(), slot, expected)) {
                    result = "槽位已变化，请重试";
                    return;
                }
                var context = equipmentContext();
                var system = context == null ? null
                        : context.getFirst().carriage(context.getSecond()).getSystem(MonitorModule.DEVICE);
                // A carried cabinet is a snapshot. Read it again after the removed item's
                // write-through so the exchange cannot overwrite other slots with stale data.
                if (action.equals("slot") && system != null && expected != null) {
                    system.flush(expected);
                    access = devices();
                    if (access == null || !matches(access.inventory(), slot, expected)) {
                        result = "槽位已变化，请重试";
                        return;
                    }
                }
                if (action.equals("operate")) {
                    if (expected == null) return;
                    var runtime =
                            system != null
                                    ? system.device(expected)
                                    : context == null && entity < 0
                                            ? access.inventory().stationaryRuntime(expected)
                                            : null;
                    if (runtime == null || runtime.selector().isEmpty()) return;
                    runtime.operate(owner);
                    if (system != null) system.flush(expected);
                    else access.save().accept(access.inventory());
                    result = runtime.selector();
                    return;
                }
                result = access.inventory().exchange(owner, slot);
                access.save().accept(access.inventory());
                if (expected != null && system != null && system.device(expected) != null
                        && access.inventory().entries().stream().noneMatch(i -> i.id().equals(expected)))
                    system.removeDevice(context.getSecond(), expected);
                if (context != null) MountedCabDevices.invalidate(context.getFirst().carriage(context.getSecond()));
                return;
            }
            if (be instanceof PassingSignalBlockEntity signal) {
                if (signal.signal() == null) {
                    result = "请先关联轨道位置与朝向";
                    return;
                }
                if (action.startsWith("number:")) {
                    signal.signal().number(action.substring(7));
                    result = "信号编号已保存";
                    be.setChanged();
                    com.simibubi.create.Create.RAILWAYS.markTracksDirty();
                }
            }
        } catch (IllegalArgumentException ex) {
            result = "无效设备操作";
        }
    }

    private EquipmentPackets.State snapshot() {
        var rows = new ArrayList<String>();
        var slots = new ArrayList<EquipmentPackets.Slot>();
        var be = equipment();
        var access = devices();
        if (access != null) {
            var inventory = access.inventory();
            boolean fixed = inventory.layout().fixed() != null;
            rows.add(
                    fixed
                            ? inventory.layout().fixed().title()
                            : "设备槽位 · " + inventory.size() + " 槽");
            var context = equipmentContext();
            var system =
                    context == null ? null : context.getFirst().carriage(context.getSecond()).getSystem(MonitorModule.DEVICE);
            for (int i = 0; i < access.inventory().size(); i++) {
                if (inventory.origin(i) != i) continue;
                int slot = i;
                var item =
                        access.inventory().entries().stream()
                                .filter(e -> e.slot() == slot)
                                .findFirst();
                var e = item.orElse(null);
                var runtime =
                        e == null
                                ? null
                                : system != null
                                        ? system.device(e.id())
                                        : context == null && entity < 0
                                                ? inventory.stationaryRuntime(e.id())
                                                : null;
                if(runtime instanceof AirMachine machine)rows.addAll(machine.gauges());
                slots.add(
                        new EquipmentPackets.Slot(
                                i,
                                e == null ? null : e.id(),
                                e == null ? null : e.type().id(),
                                e == null ? "空槽位" : inventory.title(i),
                                system != null && e != null ? system.status(e.id())
                                        : runtime == null ? DeviceRuntime.Status.offline() : runtime.status(),
                                runtime == null ? "" : runtime.selector(),
                                fixed));
            }
            if (!fixed) rows.add("手持设备点击空槽安装，点击设备名称卸载");
        } else if (be instanceof PassingSignalBlockEntity signal) {
            rows.add("通过信号机");
            rows.add(signal.signal() == null ? "未关联轨道" : "编号：" + signal.signal().number());
            rows.add("输入数字／字母，回车保存；轨道朝向由放置工具指定");
        } else if (be instanceof LogicalTurnoutBlockEntity turnout) {
            rows.add("转辙机");
            var device = turnout.turnout();
            if (device == null) rows.add("未关联轨道");
            else {
                var l = device.motor;
                rows.add("位置表示　" + positionName(l.proof()));
                rows.add("行程　" + l.stroke() + " / " + PointMachine.END);
                rows.add(l.locked() ? "进路锁闭" : "进路解锁");
                if (l.moving()) rows.add("转换中");
                if (l.cranked()) rows.add("已插入手摇把");
                if (l.damaged()) rows.add("挤岔损坏");
            }
        }
        rows.add(result);
        return new EquipmentPackets.State(rows, slots);
    }

    private static String positionName(TurnoutLogic.Position position) {
        return switch (position) {
            case NORMAL -> "定位";
            case REVERSE -> "反位";
            case UNKNOWN -> "失表示";
        };
    }

    public static void tick(PlayerTickEvent.Post event) {
        if (event.getEntity() instanceof ServerPlayer p
                && p.containerMenu instanceof ModularUIContainerMenu m
                && m.uiHolder instanceof EquipmentMenu menu) {
            if (!menu.isStillValid(p)) {
                p.closeContainer();
                return;
            }
            var next = menu.snapshot();
            if (!next.equals(menu.view)) {
                menu.view = next;
                net.neoforged.neoforge.network.PacketDistributor.sendToPlayer(
                        p, new EquipmentPackets.View(m.containerId, next));
            }
        }
    }

    @Override
    public ModularUI createUI(Player p) {
        return cn.kycraft.kuayue.spi.ui.ClientUiHooks.create(
                this,
                p,
                () ->
                        ModularUI.of(
                                UI.of(
                                        new UIElement().layout(l -> l.width(540).height(330)),
                                        List.of(),
                                        s -> Size.of(540, 330)),
                                p));
    }
}
