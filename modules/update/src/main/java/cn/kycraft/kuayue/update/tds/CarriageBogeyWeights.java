package cn.kycraft.kuayue.update.tds;

import cn.kycraft.kuayue.update.tds.BogeyWeightDeviceSystem.BogeyKey;
import cn.kycraft.kuayue.update.tds.BogeyWeightDeviceSystem.BogeyWeightEntry;
import cn.kycraft.lattice.create.content.train.device.CarriageDeviceManager;
import cn.kycraft.lattice.create.content.train.device.CarriageDeviceSystem;
import cn.kycraft.lattice.create.registration.train.CarriageSystemReg;

import net.minecraft.resources.ResourceLocation;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/** A bogey type may be installed more than once. Never key physical instances by type. */
public final class CarriageBogeyWeights implements CarriageDeviceSystem {
    public static final CarriageSystemReg<CarriageBogeyWeights> TYPE =
            CarriageSystemReg.create(
                    ResourceLocation.parse("kuayue:installed_bogeys"), CarriageBogeyWeights::new);

    private final CarriageDeviceManager car;

    private CarriageBogeyWeights(CarriageDeviceManager car) {
        this.car = car;
    }

    public List<BogeyKey> keys() {
        var keys = new ArrayList<BogeyKey>(2);
        for (var bogey : car.carriage().bogeys) {
            if (bogey != null && bogey.getStyle() != null && bogey.getSize() != null)
                keys.add(new BogeyKey(bogey.getStyle().id, bogey.getSize().id()));
        }
        return List.copyOf(keys);
    }

    public List<BogeyWeightEntry> installed() {
        var catalog = car.trainManager().getSystem(BogeyWeightDeviceSystem.TYPE);
        if (catalog == null) return List.of();
        return keys().stream()
                .map(key -> catalog.getEntry(key.styleId(), key.sizeId()))
                .filter(Objects::nonNull)
                .toList();
    }
}
