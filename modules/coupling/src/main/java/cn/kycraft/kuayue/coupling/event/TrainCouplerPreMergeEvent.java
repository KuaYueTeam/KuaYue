package cn.kycraft.kuayue.coupling.event;

import net.neoforged.bus.api.Event;
import net.neoforged.bus.api.ICancellableEvent;

import java.util.UUID;

/**
 * Posted on the server immediately before two trains merge through compatible couplers.
 * Listeners may cancel the event to prevent the merge.
 */
public final class TrainCouplerPreMergeEvent extends Event implements ICancellableEvent {

    private final UUID locoId;
    private final UUID carriageId;
    private final boolean locoHead;
    private final boolean carriageTail;
    private final float spacing;

    public TrainCouplerPreMergeEvent(
            UUID locoId,
            UUID carriageId,
            boolean locoHead,
            boolean carriageTail,
            float spacing
    ) {
        this.locoId = locoId;
        this.carriageId = carriageId;
        this.locoHead = locoHead;
        this.carriageTail = carriageTail;
        this.spacing = spacing;
    }

    public UUID getLocoId() {
        return locoId;
    }

    public UUID getCarriageId() {
        return carriageId;
    }

    public boolean isLocoHead() {
        return locoHead;
    }

    public boolean isCarriageTail() {
        return carriageTail;
    }

    public float getSpacing() {
        return spacing;
    }
}
