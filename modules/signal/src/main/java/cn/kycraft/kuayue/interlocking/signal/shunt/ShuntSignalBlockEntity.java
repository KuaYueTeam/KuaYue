package cn.kycraft.kuayue.interlocking.signal.shunt;

import cn.kycraft.kuayue.interlocking.signal.SignalConfiguration;
import cn.kycraft.kuayue.interlocking.signal.SignalConfigurationBehaviour;
import cn.kycraft.kuayue.interlocking.signal.SignalModule;

import com.simibubi.create.content.trains.track.TrackTargetingBehaviour;
import com.simibubi.create.foundation.blockEntity.SmartBlockEntity;
import com.simibubi.create.foundation.blockEntity.behaviour.BlockEntityBehaviour;

import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.state.BlockState;

import java.util.List;

public class ShuntSignalBlockEntity extends SmartBlockEntity {
    public ShuntSignalBlockEntity(BlockPos pos, BlockState state) {
        super(SignalModule.SHUNT_SIGNAL.getBlockEntity().getEntry(), pos, state);
    }

    @Override
    public void addBehaviours(List<BlockEntityBehaviour> list) {
        var edgePoint =
                new TrackTargetingBehaviour<>(
                        this, SignalModule.SHUNT_SIGNAL.getEdgePoint().getEntry());
        list.add(edgePoint);
        list.add(
                new SignalConfigurationBehaviour(this, edgePoint, SignalConfiguration.Preset.SHUNT));
    }
}
