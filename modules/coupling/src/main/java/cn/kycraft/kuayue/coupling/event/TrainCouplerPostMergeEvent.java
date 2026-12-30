package cn.kycraft.kuayue.coupling.event;

import net.neoforged.bus.api.Event;

import java.util.UUID;

/**
 * Posted on the server after two trains have successfully merged through compatible couplers.
 *
 * <p>Both physical meeting ends ({@link #isLocoHead()}, {@link #isAttachedHead()} /
 * {@link #isCarriageTail()}) and whether the attached train was reversed
 * ({@link #shouldReverseCarriages()}) are exposed explicitly.
 */
public final class TrainCouplerPostMergeEvent extends Event {

    private final UUID locoId;
    private final UUID carriageId;
    private final boolean locoHead;
    private final boolean attachedHead;
    private final boolean shouldReverseCarriages;
    private final float spacing;

    /**
     * Creates a post-merge event with explicit meeting-end and reversal flags.
     *
     * @param locoId                 retained train UUID
     * @param carriageId             attached train UUID that was merged into {@code locoId}
     * @param locoHead               {@code true} if the retained train met at its leading/head end
     * @param attachedHead           {@code true} if the attached train met at its leading/head end
     * @param shouldReverseCarriages {@code true} if the attached train's carriages were reversed
     * @param spacing                coupling spacing in blocks
     */
    public TrainCouplerPostMergeEvent(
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
    public TrainCouplerPostMergeEvent(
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

    /** Returns {@code true} if the retained (loco) train coupled at its leading/head end. */
    public boolean isLocoHead() {
        return locoHead;
    }

    /** Returns {@code true} if the attached train coupled at its leading/head end. */
    public boolean isAttachedHead() {
        return attachedHead;
    }

    /** Alias of {@link #isAttachedHead()}. */
    public boolean isCarriageHead() {
        return attachedHead;
    }

    /** Returns {@code true} if the attached train coupled at its trailing/tail end ({@code !isAttachedHead()}). */
    public boolean isCarriageTail() {
        return !attachedHead;
    }

    /** Returns {@code true} if the attached train's carriages were reversed during the merge. */
    public boolean shouldReverseCarriages() {
        return shouldReverseCarriages;
    }

    public float getSpacing() {
        return spacing;
    }
}
