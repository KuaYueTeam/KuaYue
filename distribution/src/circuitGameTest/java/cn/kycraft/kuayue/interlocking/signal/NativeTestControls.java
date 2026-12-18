package cn.kycraft.kuayue.interlocking.signal;

import com.lycoris.loconautics.trainphysics.SableTrain;
import com.lycoris.loconautics.trainphysics.state.CreateTrainShadow;

import lib.kasuga.create.compat.createconsist.CarriageIdentity;
import lib.kasuga.create.content.train.circuit.TrainCircuitSystem;
import lib.kasuga.create.content.train.device.TrainDeviceLocation;
import lib.kasuga.create.content.train.device.TrainDeviceManager;
import lib.kasuga.create.content.train.drive.TrainDrivingControl;

import net.minecraft.core.BlockPos;

/**
 * An explicit current virtual cab for native lifecycle fixtures, never an old unloaded device port.
 */
final class NativeTestControls {
    private NativeTestControls() {}

    static TrainDeviceLocation location(SableTrain cart) {
        var train = CreateTrainShadow.of(cart.id());
        if (train == null) throw new IllegalStateException("Native shadow unavailable");
        var members = CreateTrainShadow.membersOf(train);
        for (int i = 0; i < members.size() && i < train.carriages.size(); i++) {
            if (members.get(i).cart().equals(cart.id()))
                return new TrainDeviceLocation(
                        train.id,
                        i,
                        ((CarriageIdentity) train.carriages.get(i)).kasuga$carriageId(),
                        BlockPos.ZERO);
        }
        throw new IllegalStateException("Native carriage ownership unavailable");
    }

    static TrainDrivingControl controls(SableTrain cart) {
        return new TrainDrivingControl(
                        TrainDeviceManager.getManager(CreateTrainShadow.of(cart.id())).circuit())
                .at(location(cart));
    }

    static void mode(SableTrain cart, TrainCircuitSystem.TractionMode mode) {
        TrainDeviceManager.getManager(CreateTrainShadow.of(cart.id()))
                .circuit()
                .setTractionMode(location(cart), mode);
    }
}
