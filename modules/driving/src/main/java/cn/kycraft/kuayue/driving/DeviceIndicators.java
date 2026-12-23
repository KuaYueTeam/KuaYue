package cn.kycraft.kuayue.driving;

import cn.kycraft.lattice.create.content.train.device.TrainDeviceManager;

import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.neoforged.neoforge.network.PacketDistributor;

import java.util.*;
import java.util.function.Function;

/** Publishes the installed item manifest and lamps to world viewers without opening a menu. */
final class DeviceIndicators {
    private record Address(UUID carriage, BlockPos position) {}

    private record Sent(
            EquipmentPackets.Indicators packet, long tick, MountedCabDevices.Mounted entry) {}

    private final Map<Address, Sent> previous = new HashMap<>();

    void update(
            TrainDeviceManager manager,
            Collection<MountedCabDevices.Mounted> mounted,
            Function<UUID, cn.kycraft.lattice.content.equipment.InstalledDevice> runtime,
            long tick) {
        var groups = new LinkedHashMap<Address, List<MountedCabDevices.Mounted>>();
        for (var entry : mounted) {
            if (entry.type() == null
                    || !(entry.state().getBlock() instanceof DeviceContainer host)
                    || host.controls() && entry.type() != BuiltinDevices.LKJ_DISPLAY) continue;
            groups.computeIfAbsent(
                            new Address(entry.carriageId(), entry.localPos()),
                            key -> new ArrayList<>())
                    .add(entry);
        }
        for (var address : Set.copyOf(previous.keySet())) {
            if (groups.containsKey(address)) continue;
            var old = previous.remove(address);
            send(
                    manager,
                    old.entry(),
                    new EquipmentPackets.Indicators(
                            old.packet().entity(),
                            old.packet().position(),
                            old.packet().capacity(),
                            List.of()));
        }
        for (var group : groups.entrySet()) {
            var entry = group.getValue().getFirst();
            var indicators =
                    group.getValue().stream()
                            .map(
                                    item -> {
                                        var device = runtime.apply(item.id());
                                        return new EquipmentPackets.Indicator(
                                                item.slot(),
                                                item.id(),
                                                device == null
                                                        ? DeviceRuntime.Lamp.OFF
                                                        : device.status().lamp(),
                                                device instanceof LkjInstrument lkj
                                                        && lkj.cardInserted(),
                                                ((DeviceContainer) item.state().getBlock())
                                                        .deviceLayout()
                                                        .span(item.type()),
                                                item.title(),
                                                device == null ? "" : device.selector());
                                    })
                            .toList();
            BlockPos position = entry.localPos();
            if (entry.entity() == null) {
                for (var carrier :
                        cn.kycraft.lattice.create.compat.drive.ExternalTrainCarriers.carriers(
                                manager))
                    if (carrier.location(BlockPos.ZERO).carriageId().equals(entry.carriageId())) {
                        position = carrier.origin().offset(entry.localPos());
                        break;
                    }
            }
            var packet =
                    new EquipmentPackets.Indicators(
                            entry.entity() == null ? -1 : entry.entity().getId(),
                            position,
                            ((DeviceContainer) entry.state().getBlock()).deviceSlots(),
                            indicators);
            var old = previous.get(group.getKey());
            if (old != null && old.packet().equals(packet) && tick - old.tick() < 20) continue;
            previous.put(group.getKey(), new Sent(packet, tick, entry));
            send(manager, entry, packet);
        }
    }

    private static void send(
            TrainDeviceManager manager,
            MountedCabDevices.Mounted entry,
            EquipmentPackets.Indicators packet) {
        var position = packet.position();
        if (entry.entity() != null) {
            if (!entry.entity().isRemoved())
                PacketDistributor.sendToPlayersTrackingEntity(entry.entity(), packet);
        } else if (entry.level() instanceof ServerLevel level) {
            var location = position.getCenter();
            for (var carrier :
                    cn.kycraft.lattice.create.compat.drive.ExternalTrainCarriers.carriers(manager))
                if (carrier.location(BlockPos.ZERO).carriageId().equals(entry.carriageId())) {
                    location = carrier.worldPosition(position);
                    break;
                }
            PacketDistributor.sendToPlayersNear(
                    level, null, location.x, location.y, location.z, 64, packet);
        }
    }
}
