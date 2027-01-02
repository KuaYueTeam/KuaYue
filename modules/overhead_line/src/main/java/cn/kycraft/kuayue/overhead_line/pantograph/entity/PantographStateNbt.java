package cn.kycraft.kuayue.overhead_line.pantograph.entity;

import cn.kycraft.kuayue.overhead_line.pantograph.mechanics.PantographControllerSnapshot;
import cn.kycraft.kuayue.overhead_line.pantograph.mechanics.PantographMechanicalState;
import net.minecraft.nbt.CompoundTag;
import org.jetbrains.annotations.Nullable;

/**
 * Pure NBT codec for {@link PantographControllerSnapshot}. The field set mirrors the snapshot
 * one-to-one so a saved controller can be restored without loss. The same layout is used for a
 * block entity's own NBT and for a contraption actor's extra data.
 */
public final class PantographStateNbt {
    /** Sub-tag used inside a block entity or actor data compound. */
    public static final String TAG = "PantographState";
    public static final String RAISE_COMMAND = "RaiseCommand";
    private static final String LEGACY_CONFIG = "PantographConfig";

    private static final String PREVIOUS_HEIGHT = "PreviousHeight";
    private static final String CURRENT_HEIGHT = "CurrentHeight";
    private static final String TARGET_HEIGHT = "TargetHeight";
    private static final String VERTICAL_VELOCITY = "VerticalVelocity";
    private static final String CONTACT_HEIGHT = "ContactHeight";
    private static final String RAISED_COMMAND = "RaisedCommand";
    private static final String MECHANICAL_STATE = "MechanicalState";
    private static final String IN_CONTACT = "InContact";
    private static final String ENERGIZED = "Energized";
    private static final String UNAVAILABLE_TICKS = "UnavailableTicks";
    private static final String OFFLINE_CHASING = "OfflineChasing";
    private static final String TICK_COUNTER = "TickCounter";

    private PantographStateNbt() {
    }

    /** Writes every snapshot component into {@code tag}. */
    public static void write(CompoundTag tag, PantographControllerSnapshot snapshot) {
        tag.putDouble(PREVIOUS_HEIGHT, snapshot.previousHeight());
        tag.putDouble(CURRENT_HEIGHT, snapshot.currentHeight());
        tag.putDouble(TARGET_HEIGHT, snapshot.targetHeight());
        tag.putDouble(VERTICAL_VELOCITY, snapshot.verticalVelocity());
        tag.putDouble(CONTACT_HEIGHT, snapshot.contactHeight());
        tag.putBoolean(RAISED_COMMAND, snapshot.raisedCommand());
        tag.putString(MECHANICAL_STATE, snapshot.mechanicalState() == null
                ? "" : snapshot.mechanicalState().name());
        tag.putBoolean(IN_CONTACT, snapshot.inContact());
        tag.putBoolean(ENERGIZED, snapshot.energized());
        tag.putInt(UNAVAILABLE_TICKS, snapshot.unavailableTicks());
        tag.putBoolean(OFFLINE_CHASING, snapshot.offlineChasing());
        tag.putLong(TICK_COUNTER, snapshot.tickCounter());
    }

    /** Writes the snapshot into the canonical sub-tag of {@code parent}. */
    public static void writeTo(CompoundTag parent, PantographControllerSnapshot snapshot) {
        parent.remove(LEGACY_CONFIG);
        CompoundTag state = new CompoundTag();
        write(state, snapshot);
        parent.put(TAG, state);
    }

    /**
     * Reads a snapshot from {@code parent}'s canonical sub-tag.
     *
     * @return the snapshot, or {@code null} when any field is missing or malformed
     */
    @Nullable
    public static PantographControllerSnapshot readFrom(CompoundTag parent) {
        if (!parent.contains(TAG, CompoundTag.TAG_COMPOUND)) {
            return null;
        }
        return read(parent.getCompound(TAG));
    }

    /**
     * Reads a snapshot from a flat compound.
     *
     * @return the snapshot, or {@code null} when any field is missing or malformed (the controller
     * restore then falls back to a safe lowered controller)
     */
    @Nullable
    public static PantographControllerSnapshot read(CompoundTag tag) {
        if (!hasAll(tag)) {
            return null;
        }
        String stateName = tag.getString(MECHANICAL_STATE);
        PantographMechanicalState state;
        try {
            state = PantographMechanicalState.valueOf(stateName);
        } catch (IllegalArgumentException e) {
            return null;
        }
        return new PantographControllerSnapshot(
                tag.getDouble(PREVIOUS_HEIGHT),
                tag.getDouble(CURRENT_HEIGHT),
                tag.getDouble(TARGET_HEIGHT),
                tag.getDouble(VERTICAL_VELOCITY),
                tag.getDouble(CONTACT_HEIGHT),
                tag.getBoolean(RAISED_COMMAND),
                state,
                tag.getBoolean(IN_CONTACT),
                tag.getBoolean(ENERGIZED),
                tag.getInt(UNAVAILABLE_TICKS),
                tag.getBoolean(OFFLINE_CHASING),
                tag.getLong(TICK_COUNTER));
    }

    private static boolean hasAll(CompoundTag tag) {
        return tag.contains(PREVIOUS_HEIGHT, CompoundTag.TAG_DOUBLE)
                && tag.contains(CURRENT_HEIGHT, CompoundTag.TAG_DOUBLE)
                && tag.contains(TARGET_HEIGHT, CompoundTag.TAG_DOUBLE)
                && tag.contains(VERTICAL_VELOCITY, CompoundTag.TAG_DOUBLE)
                && tag.contains(CONTACT_HEIGHT, CompoundTag.TAG_DOUBLE)
                && tag.contains(RAISED_COMMAND, CompoundTag.TAG_BYTE)
                && tag.contains(MECHANICAL_STATE, CompoundTag.TAG_STRING)
                && tag.contains(IN_CONTACT, CompoundTag.TAG_BYTE)
                && tag.contains(ENERGIZED, CompoundTag.TAG_BYTE)
                && tag.contains(UNAVAILABLE_TICKS, CompoundTag.TAG_INT)
                && tag.contains(OFFLINE_CHASING, CompoundTag.TAG_BYTE)
                && tag.contains(TICK_COUNTER, CompoundTag.TAG_LONG);
    }
}
