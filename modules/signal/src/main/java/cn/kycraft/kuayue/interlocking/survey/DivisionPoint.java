package cn.kycraft.kuayue.interlocking.survey;

import cn.kycraft.kuayue.interlocking.signal.SignalModule;

import com.simibubi.create.content.trains.graph.EdgePointType;
import com.simibubi.create.content.trains.signal.TrackEdgePoint;

import net.minecraft.core.BlockPos;
import net.minecraft.world.level.LevelAccessor;
import net.minecraft.world.level.block.entity.BlockEntity;

/** A survey cut only. It has no block entity at the rail, signal group or axle callback. */
public final class DivisionPoint extends TrackEdgePoint {
    @Override
    public boolean canMerge() {
        return false;
    }

    @Override
    public boolean canCoexistWith(EdgePointType<?> type, boolean front) {
        return type == SignalModule.INSULATOR.getEdgePoint().getEntry();
    }

    // The world index restores owned points after a graph rebuild, without loading the sign.
    @Override
    public void invalidate(LevelAccessor level) {}

    @Override
    public void blockEntityAdded(BlockEntity be, boolean front) {}

    @Override
    public void blockEntityRemoved(BlockPos pos, boolean front) {}
}
