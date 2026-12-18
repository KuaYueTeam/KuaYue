package cn.kycraft.kuayue.interlocking.signal.circuit;

import net.minecraft.server.MinecraftServer;
import net.neoforged.bus.api.Event;
import cn.kycraft.lattice.create.content.train.event.RailContactOwner;

import java.util.Set;
import java.util.UUID;

/** Posted on the server after all wheel contacts have been collected for the tick. */
public final class TrackCircuitOccupancyChangedEvent extends Event {
    public final MinecraftServer server;
    public final UUID circuitId;
    public final Set<RailContactOwner> previousOwners;
    public final Set<RailContactOwner> currentOwners;

    TrackCircuitOccupancyChangedEvent(MinecraftServer server, UUID circuitId, Set<RailContactOwner> previous, Set<RailContactOwner> current) {
        this.server = server;
        this.circuitId = circuitId;
        this.previousOwners = Set.copyOf(previous);
        this.currentOwners = Set.copyOf(current);
    }
}
