package cn.kycraft.kuayue.interlocking.signal.axle;

import cn.kycraft.kuayue.interlocking.signal.SignalModule;
import com.simibubi.create.content.trains.track.TrackTargetingBehaviour;
import com.simibubi.create.foundation.blockEntity.SmartBlockEntity;
import com.simibubi.create.foundation.blockEntity.behaviour.BlockEntityBehaviour;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.state.BlockState;
import java.util.List;

public final class AxleCounterBlockEntity extends SmartBlockEntity {
    private TrackTargetingBehaviour<AxleCounter> target;

    public AxleCounterBlockEntity(BlockPos pos, BlockState state) {
        super(SignalModule.AXLE_COUNTER.getBlockEntity().getEntry(), pos, state);
    }

    @Override
    public void addBehaviours(List<BlockEntityBehaviour> behaviours) {
        target = new TrackTargetingBehaviour<>(this, SignalModule.AXLE_COUNTER.getEdgePoint().getEntry());
        behaviours.add(target);
    }

    public AxleCounter counter() { return target.getEdgePoint(); }

    public boolean resetCounter() {
        var c = counter();
        if (c == null
                || level instanceof net.minecraft.server.level.ServerLevel server
                        && cn.kycraft.kuayue.interlocking.signal.line.TerminalLines.get(server)
                                .inUse(c.id)) return false;
        c.reset();
        setChanged();
        return true;
    }
}
