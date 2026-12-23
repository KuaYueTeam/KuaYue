package cn.kycraft.kuayue.interlocking.signal.circuit;

import cn.kycraft.kuayue.interlocking.signal.SignalModule;

import cn.kycraft.lattice.create.content.train.device.*;
import cn.kycraft.lattice.create.content.train.signal.CustomBoundary;

import net.neoforged.neoforge.common.NeoForge;

/** Physical insulation passage; no signal aspect or location is inferred from occupancy. */
public class TrackInsulator extends CustomBoundary implements AxlePassageSensor {
    /** Symmetric with the project signal markers; stations and duplicate joints stay disallowed. */
    @Override
    public boolean canCoexistWith(
            com.simibubi.create.content.trains.graph.EdgePointType<?> otherType, boolean front) {
        return otherType == SignalModule.TERMINAL.getEntry()
                || otherType == SignalModule.DIVISION_POINT.getEntry()
                || otherType == SignalModule.STATION_ENTRY.getEdgePoint().getEntry()
                || otherType == SignalModule.STATION_EXIT.getEdgePoint().getEntry()
                || otherType == SignalModule.SHUNT_SIGNAL.getEdgePoint().getEntry()
                || otherType == SignalModule.PASSING_SIGNAL.getEdgePoint().getEntry();
    }

    @Override
    public void onAxlePassage(TrainDeviceManager train, boolean towardsPrimary) {
        recordSweptSegments(train);
    }

    @Override
    public void onAxlePassage(
            TrainDeviceManager train, boolean towardsPrimary, AxleReference reference) {
        recordSweptSegments(train);
        if (reference == null) return;
        NeoForge.EVENT_BUS.post(new InsulatorPassageEvent(train, reference, getId()));
    }

    private void recordSweptSegments(TrainDeviceManager train) {
        if (train == null) return;
        var connector = train.getSystem(SignalModule.BOGEY_CIRCUIT_CONNECTOR);
        if (connector == null) return;
        connector.recordSweptSegment(getGroupId(true));
        connector.recordSweptSegment(getGroupId(false));
    }
}
