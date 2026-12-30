package cn.kycraft.kuayue.coupling.attachment;

import static cn.kycraft.kuayue.coupling.attachment.EndFittingBlock.*;

import cn.kycraft.kuayue.coupling.conductor.TrainConductorScanner;

import com.simibubi.create.content.contraptions.StructureTransform;
import com.simibubi.create.content.trains.entity.Train;

import net.minecraft.core.*;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.level.LevelAccessor;
import net.minecraft.world.level.block.state.BlockState;

import java.util.*;

/** Check the complete landing before Create places the first carriage. */
public final class FittingPlacement {
    private FittingPlacement() {}

    public static boolean canReturn(Train train, Direction direction, BlockPos station) {
        var system = TrainConductorScanner.ensureTrainIndexed(train);
        var plans = new HashMap<BlockPos, BlockState>();
        int offset = 1;
        boolean backwards = train.currentlyBackwards;
        for (int i = 0; i < train.carriages.size(); i++) {
            int index = backwards ? train.carriages.size() - 1 - i : i;
            var car = train.carriages.get(index);
            var entity = car.anyAvailableEntity();
            if (entity == null) return false;
            var origin =
                    station.relative(direction, offset + (backwards ? car.bogeySpacing : 0))
                            .below(car.leadingBogey().isUpsideDown() ? 2 : 0);
            var transform =
                    new StructureTransform(origin, 0f, entity.getInitialYaw() - entity.yaw, 0f);
            for (var info : entity.getContraption().getBlocks().values()) {
                var pos = transform.apply(info.pos());
                var actual = entity.level().getBlockState(pos);
                var previous = plans.get(pos);
                if (!(info.state().getBlock() instanceof EndFittingBlock)) {
                    if (actual.getBlock() instanceof EndFittingBlock
                            || previous != null && previous.getBlock() instanceof EndFittingBlock)
                        return false;
                    plans.put(pos, info.state());
                    continue;
                }
                var state = transform.apply(info.state());
                if (previous != null && !actual.isAir()) return false;
                var occupied = previous != null ? previous : actual;
                if (!accepts(occupied, state)) return false;
                plans.put(pos, state.setValue(DUAL, !occupied.isAir()));
                if (info.nbt() == null) return false;
                if (system != null && system.isIndexedFor(train)) {
                    var fitting = system.getCarriages().get(index).ports.at(info.pos());
                    if (fitting != null) info.nbt().put("Port", fitting.port().save());
                }
                var port = EndPort.read(info.nbt().getCompound("Port"));
                if (port == null || !port.line().equals(((EndFittingBlock) state.getBlock()).line))
                    return false;
            }
            offset += car.bogeySpacing;
            if (i < train.carriageSpacing.size())
                offset +=
                        train.carriageSpacing.get(
                                backwards ? train.carriageSpacing.size() - 1 - i : i);
        }
        return true;
    }

    /**
     * Drops any unsettled pending refund cables recorded on {@code mount} at its live world outlet.
     * Returns {@code true} if one or more pending cables were settled.
     */
    public static boolean settlePendingCables(
            com.simibubi.create.content.trains.entity.CarriageContraptionEntity entity,
            Direction assemblyDirection,
            CarriagePorts.Mount mount) {
        if (entity == null
                || assemblyDirection == null
                || mount == null
                || entity.level().isClientSide
                || mount.port().pendingRefundCables() <= 0) {
            return false;
        }
        var pos = BlockPos.containing(entity.toGlobalVector(mount.outlet(assemblyDirection), 1));
        int pending = mount.port().takePendingRefundCables();
        for (int i = 0; i < pending; i++) {
            net.minecraft.world.level.block.Block.popResource(
                    entity.level(), pos, new net.minecraft.world.item.ItemStack(EndFittings.CABLE.get()));
        }
        return pending > 0;
    }

    // A pair restored into one block keeps its cable. Integrated sockets have no storage in
    // the world, so return their cable at the joint before the train entities disappear.
    public static void releaseCable(Train train, int index, boolean landing) {
        var system = cn.kycraft.kuayue.coupling.device.CouplingDeviceSystem.get(train);
        if (system == null || index + 1 >= system.getCarriages().size()) return;
        var left = system.getCarriages().get(index).ports;
        var right = system.getCarriages().get(index + 1).ports;
        var a = train.carriages.get(index).anyAvailableEntity();
        var b = train.carriages.get(index + 1).anyAvailableEntity();
        var car = a != null ? a : b;
        if (car == null || car.level().isClientSide) return;
        var axis =
                ((com.simibubi.create.content.trains.entity.CarriageContraption)
                                car.getContraption())
                        .getAssemblyDirection();
        for (var local : left.all()) {
            if (local.leading() || !local.port().line().electrical()) continue;
            var peer = right.mateOf(local);
            if (peer == null) {
                if (a != null) settlePendingCables(a, axis, local);
                continue;
            }
            if (landing && local.socket() == null && peer.socket() == null) {
                continue;
            }
            var mount = a != null ? local : peer;
            var pos = BlockPos.containing(car.toGlobalVector(mount.outlet(axis), 1));
            dropCable(car.level(), pos, local.port(), peer.port());
            if (landing) {
                local.port().detach();
                peer.port().detach();
                PortInteraction.update(a, local);
                PortInteraction.update(b, peer);
            }
        }
        if (b != null) {
            for (var remote : right.all()) {
                if (remote.leading() && remote.port().line().electrical()) {
                    settlePendingCables(b, axis, remote);
                }
            }
        }
    }

    private static boolean accepts(BlockState existing, BlockState single) {
        return existing.isAir()
                || EndFittingBlock.accepts(existing, ((EndFittingBlock) single.getBlock()).line)
                        && !existing.getValue(DUAL)
                        && existing.getValue(FACING) == single.getValue(FACING).getOpposite();
    }

    public static boolean restore(
            LevelAccessor level, BlockPos pos, BlockState state, CompoundTag tag) {
        var existing = level.getBlockState(pos);
        if (!accepts(existing, state) || tag == null) return true;
        var port = EndPort.read(tag.getCompound("Port"));
        if (port == null) return true;
        if (existing.isAir()) level.setBlock(pos, state, 3);
        if (level.getBlockEntity(pos) instanceof FittingEntity mount) {
            mount.install(state.getValue(FACING), port, false);
            level.scheduleTick(pos, level.getBlockState(pos).getBlock(), 1);
        }
        return true;
    }
}
