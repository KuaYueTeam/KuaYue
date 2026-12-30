package cn.kycraft.kuayue.driving;

import com.lycoris.loconautics.config.LoconauticsConfig;
import com.lycoris.loconautics.trainphysics.SableTrain;
import com.lycoris.loconautics.trainphysics.TrainConsist;
import com.lycoris.loconautics.trainphysics.drive.TrainPropulsion;
import com.lycoris.loconautics.trainphysics.state.CreateTrainShadow;
import com.lycoris.loconautics.trainphysics.state.SableTrainRegistry;
import com.simibubi.create.content.trains.entity.Train;
import dev.ryanhcode.sable.api.sublevel.SubLevelContainer;
import dev.ryanhcode.sable.sublevel.ServerSubLevel;
import net.minecraft.server.level.ServerLevel;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/** Only loaded when the optional Loconautics backend is present. */
final class LkjLoconautics {
    private LkjLoconautics() {}

    static LkjPerformance ratings(Train train, int index, double observedAcceleration) {
        var members = CreateTrainShadow.membersOf(train);
        var cart = index < 0 || index >= members.size() ? null : SableTrainRegistry.get(members.get(index).cart());
        return ratings(cart, observedAcceleration);
    }

    static LkjPerformance ratings(SableTrain cart, double observedAcceleration) {
        double brake = TrainPropulsion.brakeDecelLimit();
        // applyDynamics puts braking, reversal and hold limits into the same field as traction.
        if (cart != null && cart.isPowered() && !cart.isBraked() && !cart.brakeHold()
                && cart.targetSpeed() * cart.speed() >= 0
                && Math.abs(cart.targetSpeed()) > Math.abs(cart.speed())) {
            double traction = cart.isPhysics() ? observedAcceleration
                    : cart.accel() / TrainPropulsion.MPS2_TO_BPT2;
            if (Double.isFinite(traction) && traction > 0)
                return new LkjPerformance(cart.isPhysics() ? "航空学 实测牵引" : "航空学 牵引", traction, brake);
        }
        return new LkjPerformance("航空学 基准", LoconauticsConfig.DYNAMICS_BASE_ACCELERATION.get(), brake);
    }

    static List<Double> weigh(ServerLevel level, UUID body) {
        var source = SableTrainRegistry.bySubLevel(body);
        if (source == null) return List.of();
        var shadow = CreateTrainShadow.of(source.id());
        var masses = new ArrayList<Double>();
        if (shadow != null) {
            for (var member : CreateTrainShadow.membersOf(shadow)) {
                var car = SableTrainRegistry.get(member.cart());
                masses.add(car == null || car.car() == null ? Double.NaN
                        : mass(car.level(), car.car().subLevelId()));
            }
        }
        return masses.isEmpty() ? List.of(mass(level, body)) : masses;
    }

    private static double mass(ServerLevel level, UUID id) {
        var container = SubLevelContainer.getContainer(level);
        if (container == null || !(container.getSubLevel(id) instanceof ServerSubLevel body)
                || body.isRemoved()) return Double.NaN;
        // The same block mass calculation as TrainPropulsion, only on an explicit reading.
        return TrainConsist.subLevelMass(body);
    }
}
