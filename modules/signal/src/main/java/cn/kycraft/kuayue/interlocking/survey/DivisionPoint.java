package cn.kycraft.kuayue.interlocking.survey;

import cn.kycraft.kuayue.interlocking.signal.SignalModule;

import com.simibubi.create.content.trains.graph.EdgePointType;
import com.simibubi.create.content.trains.graph.TrackGraph;

import net.minecraft.core.BlockPos;
import net.minecraft.world.level.LevelAccessor;
import net.minecraft.world.level.block.entity.BlockEntity;

/** A survey cut only. It has no block entity at the rail, signal group or axle callback. */
public final class DivisionPoint extends BoundaryArchive.StoredCut {
    private boolean checkAfterLoad = true;

    @Override
    public void tick(TrackGraph graph, boolean preTrains) {
        if (!checkAfterLoad) return;
        checkAfterLoad = false;
        BoundaryOwner.changed(graph, this);
    }

    @Override
    public boolean canMerge() {
        return false;
    }

    @Override
    public boolean canCoexistWith(EdgePointType<?> type, boolean front) {
        return type == SignalModule.INSULATOR.getEdgePoint().getEntry();
    }

    @Override
    public void onRemoved(TrackGraph graph) {
        checkAfterLoad = true;
        BoundaryOwner.changed(graph, this);
    }

    // The world index restores owned points after a graph rebuild, without loading the sign.
    @Override
    public void invalidate(LevelAccessor level) {
        if (level instanceof net.minecraft.server.level.ServerLevel server)
            BoundaryLinks.get(server).pending = true;
    }

    @Override
    public void blockEntityAdded(BlockEntity be, boolean front) {}

    @Override
    public void blockEntityRemoved(BlockPos pos, boolean front) {}
}
