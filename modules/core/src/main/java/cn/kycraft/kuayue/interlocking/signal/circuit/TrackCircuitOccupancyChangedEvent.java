package cn.kycraft.kuayue.interlocking.signal.circuit;

import net.minecraft.server.MinecraftServer;
import net.neoforged.bus.api.Event;

import java.util.Set;
import java.util.UUID;

/** Posted on the server after all wheel contacts have been collected for the tick. */
public final class TrackCircuitOccupancyChangedEvent extends Event {
    public final MinecraftServer server;
    public final UUID circuitId;
    public final Set<UUID> previousOwners;
    public final Set<UUID> currentOwners;

    TrackCircuitOccupancyChangedEvent(MinecraftServer server, UUID circuitId, Set<UUID> previous, Set<UUID> current) {
        this.server = server;
        this.circuitId = circuitId;
        this.previousOwners = Set.copyOf(previous);
        this.currentOwners = Set.copyOf(current);
    }
}
