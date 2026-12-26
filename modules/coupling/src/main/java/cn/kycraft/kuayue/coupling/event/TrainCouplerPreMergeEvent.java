package cn.kycraft.kuayue.coupling.event;

import net.neoforged.bus.api.Event;
import net.neoforged.bus.api.ICancellableEvent;
import org.jetbrains.annotations.Nullable;

import java.util.UUID;

/**
 * Posted on the server immediately before two trains merge through compatible couplers.
 *
 * <p>Listeners may cancel any merge. When {@link #areOwnersCompatible()} is {@code false}
 * (different train owners, or one owned and one unowned train), the merge is denied by default
 * unless a listener explicitly calls {@link #approveCrossOwnerMerge()} (or
 * {@link #setCrossOwnerApproved(boolean)} with {@code true}).
 */
public final class TrainCouplerPreMergeEvent extends Event implements ICancellableEvent {

    private final UUID locoId;
    private final UUID carriageId;
    private final boolean locoHead;
    private final boolean carriageTail;
    private final float spacing;
    private final @Nullable UUID locoOwnerId;
    private final @Nullable UUID carriageOwnerId;
    private final boolean ownersCompatible;
    private boolean crossOwnerApproved;

    public TrainCouplerPreMergeEvent(
            UUID locoId,
            UUID carriageId,
            boolean locoHead,
            boolean carriageTail,
            float spacing
    ) {
        this(locoId, carriageId, locoHead, carriageTail, spacing, null, null, true);
    }

    public TrainCouplerPreMergeEvent(
            UUID locoId,
            UUID carriageId,
            boolean locoHead,
            boolean carriageTail,
            float spacing,
            @Nullable UUID locoOwnerId,
            @Nullable UUID carriageOwnerId,
            boolean ownersCompatible
    ) {
        this.locoId = locoId;
        this.carriageId = carriageId;
        this.locoHead = locoHead;
        this.carriageTail = carriageTail;
        this.spacing = spacing;
        this.locoOwnerId = locoOwnerId;
        this.carriageOwnerId = carriageOwnerId;
        this.ownersCompatible = ownersCompatible;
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

    /**
     * Returns the owner UUID of the retained train ({@code null} if unowned).
     */
    public @Nullable UUID getLocoOwnerId() {
        return locoOwnerId;
    }

    /**
     * Returns the owner UUID of the train being attached ({@code null} if unowned).
     */
    public @Nullable UUID getCarriageOwnerId() {
        return carriageOwnerId;
    }

    /**
     * Returns {@code true} if both trains share identical ownership across all carriages.
     */
    public boolean areOwnersCompatible() {
        return ownersCompatible;
    }

    /**
     * Returns {@code true} if a listener explicitly authorized merging trains with incompatible owners.
     */
    public boolean isCrossOwnerApproved() {
        return crossOwnerApproved;
    }

    /**
     * Grants explicit authorization for this cross-owner merge.
     */
    public void approveCrossOwnerMerge() {
        this.crossOwnerApproved = true;
    }

    /**
     * Sets whether this cross-owner merge is explicitly authorized.
     */
    public void setCrossOwnerApproved(boolean approved) {
        this.crossOwnerApproved = approved;
    }
}
