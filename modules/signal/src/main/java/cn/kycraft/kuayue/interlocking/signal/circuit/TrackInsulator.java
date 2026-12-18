package cn.kycraft.kuayue.interlocking.signal.circuit;

import net.neoforged.neoforge.common.NeoForge;

import cn.kycraft.lattice.create.content.train.device.*;
import cn.kycraft.lattice.create.content.train.signal.CustomBoundary;

/** Physical insulation passage; no signal aspect or location is inferred from occupancy. */
public class TrackInsulator extends CustomBoundary implements AxlePassageSensor {
    /** Symmetric with the project signal markers; stations and duplicate joints stay disallowed. */
    @Override
    public boolean canCoexistWith(com.simibubi.create.content.trains.graph.EdgePointType<?> otherType, boolean front) {
        return otherType == cn.kycraft.kuayue.interlocking.signal.SignalModule.STATION_ENTRY.getEdgePoint().getEntry()
                || otherType == cn.kycraft.kuayue.interlocking.signal.SignalModule.STATION_EXIT.getEdgePoint().getEntry()
                || otherType == cn.kycraft.kuayue.interlocking.signal.SignalModule.SHUNT_SIGNAL.getEdgePoint().getEntry()
                || otherType == cn.kycraft.kuayue.interlocking.signal.SignalModule.PASSING_SIGNAL.getEdgePoint().getEntry();
    }

    @Override
    public void onAxlePassage(TrainDeviceManager train, boolean towardsPrimary) {}

    @Override
    public void onAxlePassage(
            TrainDeviceManager train, boolean towardsPrimary, AxleReference reference) {
        if (reference == null) return;
        NeoForge.EVENT_BUS.post(new InsulatorPassageEvent(train, reference, getId()));
    }
}
