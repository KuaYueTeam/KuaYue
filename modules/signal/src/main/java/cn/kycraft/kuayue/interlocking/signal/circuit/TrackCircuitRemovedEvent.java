package cn.kycraft.kuayue.interlocking.signal.circuit;

import net.neoforged.bus.api.Event;

import java.util.UUID;

/** This circuit ID has left the server's topology. Its last occupancy sample has expired. */
public final class TrackCircuitRemovedEvent extends Event {
    public final UUID circuitId;

    TrackCircuitRemovedEvent(UUID circuitId) {
        this.circuitId = circuitId;
    }
}
