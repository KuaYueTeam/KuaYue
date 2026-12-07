package cn.kycraft.kuayue.coupling.event;

import net.neoforged.bus.api.Event;

import java.util.UUID;

public final class TrainCouplerPostDivideEvent extends Event {

    private final UUID originalTrainId;
    private final UUID newTrainId;
    private final int carriageIndex;

    public TrainCouplerPostDivideEvent(UUID originalTrainId, UUID newTrainId, int carriageIndex) {
        this.originalTrainId = originalTrainId;
        this.newTrainId = newTrainId;
        this.carriageIndex = carriageIndex;
    }

    public UUID getOriginalTrainId() {
        return originalTrainId;
    }

    public UUID getNewTrainId() {
        return newTrainId;
    }

    public int getCarriageIndex() {
        return carriageIndex;
    }
}
