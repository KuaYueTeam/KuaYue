package cn.kycraft.kuayue.overhead_line.block.support;

import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;

/** Persistent, bounded edits of a hanger, shared by its GUI, mesh and wire anchors. */
public record HangerAdjustment(float lengthScale, float lift, float zDegrees) {
    public static final HangerAdjustment IDENTITY = new HangerAdjustment(1, 0, 0);
    public static final float MIN_LENGTH = 0.5f, MAX_LENGTH = 2f;
    public static final float MIN_LIFT = -1.5f, MAX_LIFT = 1.5f;
    public static final float MIN_ANGLE = -45f, MAX_ANGLE = 45f;

    public HangerAdjustment {
        if (!Float.isFinite(lengthScale) || lengthScale < MIN_LENGTH || lengthScale > MAX_LENGTH
                || !Float.isFinite(lift) || lift < MIN_LIFT || lift > MAX_LIFT
                || !Float.isFinite(zDegrees) || zDegrees < MIN_ANGLE || zDegrees > MAX_ANGLE) {
            throw new IllegalArgumentException("Invalid hanger length, lift or Z angle");
        }
    }

    public CompoundTag save() {
        var tag = new CompoundTag();
        tag.putFloat("Length", lengthScale);
        tag.putFloat("Lift", lift);
        tag.putFloat("Z", zDegrees);
        return tag;
    }

    public static HangerAdjustment load(CompoundTag tag) {
        if (!tag.contains("Length", Tag.TAG_ANY_NUMERIC) || !tag.contains("Lift", Tag.TAG_ANY_NUMERIC)
                || !tag.contains("Z", Tag.TAG_ANY_NUMERIC)) return IDENTITY;
        try { return new HangerAdjustment(tag.getFloat("Length"), tag.getFloat("Lift"), tag.getFloat("Z")); }
        catch (IllegalArgumentException invalid) { return IDENTITY; }
    }
}
