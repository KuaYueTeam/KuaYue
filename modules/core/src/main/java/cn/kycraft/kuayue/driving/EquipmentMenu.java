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
    private int entity = -1;
    public List<String> view = List.of("设备连接中");
    private String result = "";
    private long lastRequest = -1;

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
        if (entity < 0) return owner.level().getBlockEntity(pos);
        if (!(owner.level().getEntity(entity)
                        instanceof
                        com.simibubi.create.content.trains.entity.CarriageContraptionEntity
                                        carriage)
                || carriage.getContraption() == null) return null;
        var info = carriage.getContraption().getBlocks().get(pos);
        if (info == null || !(info.state().getBlock() instanceof EquipmentCabinetBlock))
            return null;
        var cabinet = new EquipmentCabinetBlockEntity(pos, info.state());
        cabinet.restoreModules(
                info.nbt() == null ? new net.minecraft.nbt.CompoundTag() : info.nbt());
        return cabinet;
    }

    @Override
    public boolean isStillValid(Player player) {
        if (player.level().isClientSide) return true;
        if (player != owner || !player.isAlive() || pos == null) return false;
        net.minecraft.world.phys.Vec3 target;
        if (entity < 0) {
            if (!player.level().hasChunkAt(pos)) return false;
            target = pos.getCenter();
            var physical = player.level().getBlockEntity(pos);
            var external =
                    physical == null
                            ? null
                            : lib.kasuga.create.compat.drive.ExternalTrainCarriers.ownership(
                                    physical);
            if (external != null)
                for (var carrier :
                        lib.kasuga.create.compat.drive.ExternalTrainCarriers.carriers(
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
        return be instanceof EquipmentCabinetBlockEntity
                || be instanceof LogicalTurnoutBlockEntity
                || be instanceof PassingSignalBlockEntity;
    }

    private lib.kasuga.structure.Pair<
                    lib.kasuga.create.content.train.device.TrainDeviceManager,
                    lib.kasuga.create.content.train.device.TrainDeviceLocation>
            equipmentContext() {
        if (entity < 0) {
            var be = owner.level().getBlockEntity(pos);
            return be == null
                    ? null
                    : lib.kasuga.create.compat.drive.ExternalTrainCarriers.ownership(be);
        }
        if (owner.level().getEntity(entity)
                instanceof
                com.simibubi.create.content.trains.entity.CarriageContraptionEntity carriage)
            return lib.kasuga.create.content.train.device.TrainDeviceManager.getManager(
                    carriage, pos);
        return null;
    }

    private void flushCabinet(EquipmentCabinetBlockEntity cabinet) {
        var context = equipmentContext();
        if (context == null) return;
        var system = context.getFirst().getSystem(MonitorModule.DEVICE);
        if (system == null) return;
        var modules = new ArrayList<IMultiSystemProvider.Module>();
        for (var module : cabinet.modules()) {
            var data = module.data().copy();
            var host = system.host(context.getSecond().carriageId(), module.id());
            if (host != null) data.put(MonitorEquipmentBlockEntity.DATA, host.save());
            modules.add(
                    new IMultiSystemProvider.Module(
                            module.id(), module.kind(), data, module.slot()));
        }
        var tag = new net.minecraft.nbt.CompoundTag();
        EquipmentCabinetBlockEntity.encode(tag, modules);
        cabinet.restoreModules(tag);
    }

    public void action(String action, long request) {
        if (request <= lastRequest
                || !(owner instanceof ServerPlayer player)
                || !isStillValid(player)) return;
        lastRequest = request;
        var be = equipment();
        try {
            if (be instanceof EquipmentCabinetBlockEntity cabinet && action.startsWith("slot:")) {
                int slot = Integer.parseInt(action.substring(5));
                flushCabinet(cabinet);
                var removed = cabinet.modules().stream().filter(m -> m.slot() == slot).findFirst();
                result = cabinet.exchange(owner, slot);
                if (removed.isPresent()
                        && cabinet.modules().stream()
                                .noneMatch(m -> m.id().equals(removed.get().id()))) {
                    var context = equipmentContext();
                    if (context != null) {
                        var system = context.getFirst().getSystem(MonitorModule.DEVICE);
                        if (system != null)
                            system.removeDevice(context.getSecond(), removed.get().id());
                    }
                }
            }
            if (be instanceof PassingSignalBlockEntity signal) {
                if (signal.signal() == null) {
                    result = "请先关联轨道位置与朝向";
                    return;
                }
                if (action.startsWith("number:")) {
                    signal.signal().number(action.substring(7));
                    result = "信号编号已保存";
                }
            }
            if (be instanceof LogicalTurnoutBlockEntity) return;
            be.setChanged();
            if (entity >= 0
                    && be instanceof EquipmentCabinetBlockEntity cabinet
                    && owner.level().getEntity(entity)
                            instanceof
                            com.simibubi.create.content.trains.entity.CarriageContraptionEntity
                                            carriage) {
                var info = carriage.getContraption().getBlocks().get(pos);
                var tag =
                        info.nbt() == null
                                ? new net.minecraft.nbt.CompoundTag()
                                : info.nbt().copy();
                EquipmentCabinetBlockEntity.encode(tag, cabinet.modules());
                carriage.getContraption()
                        .getBlocks()
                        .put(
                                pos,
                                new net.minecraft.world.level.levelgen.structure.templatesystem
                                        .StructureTemplate.StructureBlockInfo(
                                        pos, info.state(), tag));
            }
            com.simibubi.create.Create.RAILWAYS.markTracksDirty();
        } catch (IllegalArgumentException ex) {
            result = "无效设备操作";
        }
    }

    private List<String> snapshot() {
        var rows = new ArrayList<String>();
        var be = equipment();
        if (be instanceof EquipmentCabinetBlockEntity cabinet) {
            rows.add("机柜 · 四个固定模块槽");
            for (int i = 0; i < 4; i++) {
                final int slot = i;
                var module = cabinet.modules().stream().filter(m -> m.slot() == slot).findFirst();
                rows.add(
                        "槽 "
                                + (i + 1)
                                + "："
                                + module.map(m -> moduleName(m.kind()) + " / " + m.id())
                                        .orElse("空"));
            }
            rows.add("手持模块点击空槽插入；点击已有模块卸载到背包");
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
        return List.copyOf(rows);
    }

    private static String moduleName(MonitorEquipmentBlock.Kind kind) {
        return switch (kind) {
            case HOST -> "LKJ 主机";
            case CREATE -> "Create 采集箱";
            case KASUGA -> "Kasuga 采集箱";
            case LOCONAUTICS -> "Loconautics 采集箱";
            case SIMURAIL -> "Simurail 采集箱";
        };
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
        if (p.level().isClientSide)
            return cn.kycraft.kuayue.driving.client.EquipmentLayout.build(this, p);
        return ModularUI.of(
                UI.of(
                        new UIElement().layout(l -> l.width(540).height(330)),
                        List.of(),
                        s -> Size.of(540, 330)),
                p);
    }
}
