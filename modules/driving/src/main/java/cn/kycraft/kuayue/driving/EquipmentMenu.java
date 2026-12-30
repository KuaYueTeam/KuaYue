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
import net.minecraft.world.item.ItemStack;
import net.neoforged.neoforge.event.tick.PlayerTickEvent;

import java.util.*;

/** Server session shared by physical device containers and the signal commissioning panel. */
public final class EquipmentMenu implements PlayerUIMenuType.PlayerUIHolder {
    public static final ResourceLocation ID = ResourceLocation.parse("kuayue:equipment_panel");
    final Player owner;
    private BlockPos pos;
    private MenuInstallation installation;
    private int entity = -1;
    public EquipmentPackets.State view = EquipmentPackets.State.empty();
    private String result = "";
    private final cn.kycraft.lattice.core.ui.SharedAttachment.RecentRequests requests =
            new cn.kycraft.lattice.core.ui.SharedAttachment.RecentRequests();

    EquipmentMenu(Player player) {
        owner = player;
    }

    static EquipmentMenu current(Player player, int id) {
        if (player.containerMenu.containerId != id) return null;
        if (player.containerMenu instanceof EquipmentContainer container) return container.session;
        return player.containerMenu instanceof ModularUIContainerMenu m && m.uiHolder instanceof EquipmentMenu panel
                ? panel : null;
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
        var mount = holder.devices();
        if (mount != null) {
            EquipmentContainer.open(player, holder, mount.inventory().layout());
            return;
        }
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

    CabMenu controllerSession() {
        return CabMenu.controller(owner, pos, entity, installation);
    }

    DeviceAccess devices() {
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
        return entity >= 0 || be instanceof DeviceContainerEntity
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

    private cn.kycraft.lattice.create.content.train.device.CarriageDeviceManager car() {
        var context = equipmentContext();
        return context == null ? null : context.getFirst().carriage(context.getSecond());
    }

    // A carried mounting is a snapshot. Flush the item being removed, then read the current
    // inventory again so the final write cannot overwrite another unit's newly saved state.
    ItemStack transfer(int slot, UUID expected, ItemStack source) {
        if (!(owner instanceof ServerPlayer player) || !isStillValid(player)
                || !player.mayBuild() || player.isSpectator()) return null;
        boolean installing = expected == null;
        if (installing ? source.isEmpty() : !source.isEmpty()) return null;
        var access = devices();
        if (access == null || access.inventory().layout().fixed() != null
                || !matches(access.inventory(), slot, expected)
                || access.inventory().locked(slot)) return null;
        var context = equipmentContext();
        var car = context == null ? null : context.getFirst().carriage(context.getSecond());
        var system = car == null ? null : car.getSystem(MonitorModule.DEVICE);
        if (system != null && !installing) {
            system.flush(expected);
            access = devices();
            if (access == null || !matches(access.inventory(), slot, expected)
                    || access.inventory().locked(slot)) return null;
        }
        var inventory = access.inventory();
        if (installing) {
            try {
                inventory.insert(slot, source.copyWithCount(1));
            } catch (IllegalArgumentException rejected) {
                player.displayClientMessage(Component.literal(rejected.getMessage()), true);
                return null;
            }
        }
        var taken = installing ? ItemStack.EMPTY : inventory.remove(slot);
        access.save().accept(inventory);
        if (installing) source.shrink(1);
        else if (system != null && system.device(expected) != null)
            system.removeDevice(context.getSecond(), expected);
        if (car != null) MountedCabDevices.invalidate(car);
        return taken;
    }

    public void action(String action, int slot, UUID expected, long request) {
        if (!requests.add(request)
                || !(owner instanceof ServerPlayer player)
                || !isStillValid(player) || !player.mayBuild() || player.isSpectator()) return;
        var be = equipment();
        try {
            if (owner.containerMenu instanceof EquipmentContainer container && container.session == this) {
                var access = devices();
                if (access == null || expected == null || !matches(access.inventory(), slot, expected)) return;
                var inventory = access.inventory();
                switch (action) {
                    case "lock", "unlock" -> {
                        if (inventory.setLocked(slot, action.equals("lock"))) access.save().accept(inventory);
                    }
                    case "operate" -> {
                        var car = car();
                        var system = car == null ? null : car.getSystem(MonitorModule.DEVICE);
                        var runtime = system != null ? system.device(expected)
                                : car == null && entity < 0 ? inventory.stationaryRuntime(expected) : null;
                        if (runtime == null || runtime.selector().isEmpty()) return;
                        runtime.operate(owner);
                        if (system != null) system.flush(expected);
                        else access.save().accept(inventory);
                    }
                    default -> { return; }
                }
                container.broadcastChanges();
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

    // The nameplate displays a steady lamp. Sampling ticks are for the runtime and must
    // not re-send a full inventory every tick. A repeated name leaves room for the lamp label.
    static DeviceRuntime.Status panelStatus(String title, DeviceRuntime.Status status) {
        String message = status.message();
        if (message.replace(" ", "").equals(title.replace(" ", ""))) message = "";
        return new DeviceRuntime.Status(status.lamp(), message, Long.MIN_VALUE);
    }

    EquipmentPackets.State snapshot(DeviceAccess access) {
        var rows = new ArrayList<String>();
        var slots = new ArrayList<EquipmentPackets.Slot>();
        var be = equipment();
        if (access != null) {
            var inventory = access.inventory();
            var car = car();
            var system = car == null ? null : car.getSystem(MonitorModule.DEVICE);
            var items = inventory.entries().iterator();
            var next = items.hasNext() ? items.next() : null;
            for (int i = 0; i < inventory.size(); i++) {
                if (inventory.origin(i) != i) continue;
                if (next == null || next.slot() != i) {
                    slots.add(new EquipmentPackets.Slot(i, null, null, "", DeviceRuntime.Status.offline()));
                    continue;
                }
                var runtime = system != null ? system.device(next.id())
                        : car == null && entity < 0 ? inventory.stationaryRuntime(next.id()) : null;
                if (runtime instanceof AirMachine machine) rows.addAll(machine.gauges());
                var status = system != null ? system.status(next.id())
                        : runtime == null ? DeviceRuntime.Status.offline() : runtime.status();
                String title = inventory.title(i);
                slots.add(new EquipmentPackets.Slot(i, next.id(), next.type().id(), title,
                        panelStatus(title, status), runtime == null ? "" : runtime.selector(), inventory.locked(i)));
                next = items.hasNext() ? items.next() : null;
            }
        } else if (be instanceof PassingSignalBlockEntity signal) {
            rows.add("通过信号机");
            rows.add(signal.signal() == null ? "未关联轨道" : "编号：" + signal.signal().number());
            rows.add("输入数字／字母，回车保存；轨道朝向由放置工具指定");
        } else if (be instanceof LogicalTurnoutBlockEntity turnout) {
            rows.add("转辙机");
            var device = turnout.turnout();
            if (device == null) rows.add("未关联轨道");
            else {
                var l = turnout.actuator(device);
                if (device.group().doubleSlip()) rows.add("复式交分道岔　" + turnout.role());
                rows.add("位置表示　" + positionName(l.proof()));
                rows.add("行程　" + l.stroke() + " / " + PointMachine.END);
                rows.add(l.locked() ? "进路锁闭" : "进路解锁");
                if (l.moving()) rows.add("转换中");
                if (l.cranked()) rows.add("已插入手摇把");
                if (l.damaged()) rows.add("挤岔损坏");
            }
        }
        if (access == null) rows.add(result);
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
            var next = menu.snapshot(null);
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
