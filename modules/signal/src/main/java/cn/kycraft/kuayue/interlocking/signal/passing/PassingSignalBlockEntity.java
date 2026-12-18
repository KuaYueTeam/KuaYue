package cn.kycraft.kuayue.interlocking.signal.passing;

import cn.kycraft.kuayue.interlocking.signal.SignalConfiguration;
import cn.kycraft.kuayue.interlocking.signal.SignalConfigurationBehaviour;
import cn.kycraft.kuayue.interlocking.signal.SignalModule;

import com.simibubi.create.content.trains.track.TrackTargetingBehaviour;
import com.simibubi.create.foundation.blockEntity.SmartBlockEntity;
import com.simibubi.create.foundation.blockEntity.behaviour.BlockEntityBehaviour;

import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.state.BlockState;

import java.util.List;

public final class PassingSignalBlockEntity extends SmartBlockEntity {
    private TrackTargetingBehaviour<PassingSignal> target;

    public PassingSignalBlockEntity(BlockPos pos, BlockState state) {
        super(SignalModule.PASSING_SIGNAL.getBlockEntity().getEntry(), pos, state);
    }

    @Override
    public void addBehaviours(List<BlockEntityBehaviour> behaviours) {
        target =
                new TrackTargetingBehaviour<>(
                        this, SignalModule.PASSING_SIGNAL.getEdgePoint().getEntry());
        behaviours.add(target);
        behaviours.add(
                new SignalConfigurationBehaviour(this, target, SignalConfiguration.Preset.PASSING));
    }

    public TrackTargetingBehaviour<PassingSignal> target() {
        return target;
    }

    public PassingSignal signal() {
        return target.getEdgePoint();
    }
}
