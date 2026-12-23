package cn.kycraft.kuayue.interlocking.signal.circuit;

import cn.kycraft.lattice.create.content.train.device.CarriageDeviceManager;
import cn.kycraft.lattice.create.content.train.device.CarriageDeviceSystem;
import cn.kycraft.lattice.create.content.train.signal.CustomSegmentUtil;
import cn.kycraft.lattice.create.registration.train.CarriageSystemReg;

import com.simibubi.create.content.trains.entity.TravellingPoint;

import net.minecraft.resources.ResourceLocation;

import java.util.Set;
import java.util.UUID;

/**
 * Physical bodies publish their own contacts. Only a Create carriage samples these wheel points.
 */
public final class CarriageTrackContacts implements CarriageDeviceSystem {
    public static final CarriageSystemReg<CarriageTrackContacts> TYPE =
            CarriageSystemReg.create(
                    ResourceLocation.parse("kuayue:track_contacts"), CarriageTrackContacts::new);

    private final CarriageDeviceManager car;

    private CarriageTrackContacts(CarriageDeviceManager car) {
        this.car = car;
    }

    void collect(CustomSegmentUtil lookup, Set<UUID> occupied) {
        for (var bogey : car.carriage().bogeys) {
            if (bogey == null) continue;
            add(lookup, bogey.leading(), occupied);
            add(lookup, bogey.trailing(), occupied);
        }
    }

    private void add(CustomSegmentUtil lookup, TravellingPoint point, Set<UUID> occupied) {
        var circuit = TrainSignalCollector.at(lookup, car.getTrain().graph, point);
        if (circuit != null) occupied.add(circuit.id());
    }
}
