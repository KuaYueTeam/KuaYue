package cn.kycraft.kuayue.coupling.event;

import net.neoforged.bus.api.Event;
import net.neoforged.bus.api.ICancellableEvent;

import java.util.UUID;

/**
 * Posted on the server immediately before two trains merge through compatible couplers.
 * Listeners may cancel the event to prevent the merge.
 *
 * <p>Both physical meeting ends ({@link #isLocoHead()}, {@link #isAttachedHead()} /
 * {@link #isCarriageTail()}) and whether the attached train will be reversed
 * ({@link #shouldReverseCarriages()}) are exposed explicitly.
 */
public final class TrainCouplerPreMergeEvent extends Event implements ICancellableEvent {

    private final UUID locoId;
    private final UUID carriageId;
    private final boolean locoHead;
    private final boolean attachedHead;
    private final boolean shouldReverseCarriages;
    private final float spacing;

    /**
     * Creates a pre-merge event with explicit meeting-end and reversal flags.
     *
     * @param locoId                 retained train UUID
     * @param carriageId             attached train UUID being merged into {@code locoId}
     * @param locoHead               {@code true} if the retained train meets at its leading/head end
     * @param attachedHead           {@code true} if the attached train meets at its leading/head end
     * @param shouldReverseCarriages {@code true} if the attached train's carriages will be reversed
     *                               to align with the retained train ({@code locoHead == attachedHead})
     * @param spacing                coupling spacing in blocks
     */
    public TrainCouplerPreMergeEvent(
            UUID locoId,
            UUID carriageId,
            boolean locoHead,
            boolean attachedHead,
            boolean shouldReverseCarriages,
            float spacing
    ) {
        this.locoId = locoId;
        this.carriageId = carriageId;
        this.locoHead = locoHead;
        this.attachedHead = attachedHead;
        this.shouldReverseCarriages = shouldReverseCarriages;
        this.spacing = spacing;
    }

    /**
     * Backward-compatible constructor accepting {@code carriageTail} ({@code !attachedHead}) and
     * deriving {@code shouldReverseCarriages = (locoHead == !carriageTail)}.
     *
     * @deprecated Prefer the 6-argument constructor that passes {@code attachedHead} and
     * {@code shouldReverseCarriages} explicitly.
     */
    @Deprecated
    public TrainCouplerPreMergeEvent(
            UUID locoId,
            UUID carriageId,
            boolean locoHead,
            boolean carriageTail,
            float spacing
    ) {
        this(locoId, carriageId, locoHead, !carriageTail, locoHead == !carriageTail, spacing);
    }

    public UUID getLocoId() {
        return locoId;
    }

    public UUID getCarriageId() {
        return carriageId;
    }

    /** Returns {@code true} if the retained (loco) train is coupling at its leading/head end. */
    public boolean isLocoHead() {
        return locoHead;
    }

    /** Returns {@code true} if the attached train is coupling at its leading/head end. */
    public boolean isAttachedHead() {
        return attachedHead;
    }

    /** Alias of {@link #isAttachedHead()}. */
    public boolean isCarriageHead() {
        return attachedHead;
    }

    /** Returns {@code true} if the attached train is coupling at its trailing/tail end ({@code !isAttachedHead()}). */
    public boolean isCarriageTail() {
        return !attachedHead;
    }

    /** Returns {@code true} if the attached train's carriages will be reversed during the merge. */
    public boolean shouldReverseCarriages() {
        return shouldReverseCarriages;
    }

    public float getSpacing() {
        return spacing;
    }
}
