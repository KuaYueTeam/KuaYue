package cn.kycraft.kuayue.overhead_line.block.support;

import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;

/** Persistent, bounded edits of a hanger, shared by its GUI, mesh and wire anchors. */
public record HangerAdjustment(float lengthScale, float lift, float zDegrees, float offset,
                               float heightC, float heightM, int flags) {
    private static final java.util.List<String> FLAGS = java.util.List.of(
            "activeC", "activeM", "measureC", "measureM", "auto", "showC", "showM");
    private static final int DEFAULT_FLAGS = 0b0011111;

    public HangerAdjustment(float lengthScale, float lift, float zDegrees, float offset) {
        this(lengthScale, lift, zDegrees, offset, 1, 1, DEFAULT_FLAGS);
    }

    private static int mask(String key) {
        int index = FLAGS.indexOf(key);
        if (index < 0) throw new IllegalArgumentException("Unknown weight setting: " + key);
        return 1 << index;
    }

    public float setting(String key) {
        return switch (key) {
            case "heightC" -> heightC;
            case "heightM" -> heightM;
            default -> (flags & mask(key)) == 0 ? 0 : 1;
        };
    }

    public HangerAdjustment withSetting(String key, float value) {
        int next = flags;
        if (!key.equals("heightC") && !key.equals("heightM")) {
            if (value != 0 && value != 1) throw new IllegalArgumentException("Expected a toggle");
            next = value == 1 ? flags | mask(key) : flags & ~mask(key);
        }
        return new HangerAdjustment(lengthScale, lift, zDegrees, offset,
                key.equals("heightC") ? value : heightC, key.equals("heightM") ? value : heightM, next);
    }

    public HangerAdjustment(float lengthScale, float lift, float zDegrees) {
        this(lengthScale, lift, zDegrees, 0);
    }

    public static final HangerAdjustment IDENTITY = new HangerAdjustment(1, 0, 0);
    public static final float MIN_LENGTH = 0.5f, MAX_LENGTH = 2f;
    public static final float MIN_LIFT = -1.5f, MAX_LIFT = 1.5f;
    public static final float MIN_ANGLE = -45f, MAX_ANGLE = 45f;

    public HangerAdjustment {
        if (!Float.isFinite(heightC) || heightC < 0 || !Float.isFinite(heightM) || heightM < 0
                || flags < 0 || flags >= (1 << FLAGS.size())
                || !Float.isFinite(lengthScale) || lengthScale < MIN_LENGTH || lengthScale > MAX_LENGTH
                || !Float.isFinite(lift) || lift < MIN_LIFT || lift > MAX_LIFT
                || !Float.isFinite(zDegrees) || zDegrees < MIN_ANGLE || zDegrees > MAX_ANGLE
                || !Float.isFinite(offset) || Math.abs(offset) > 1) {
            throw new IllegalArgumentException("Invalid hanger parameters");
        }
    }

    public CompoundTag save() {
        var tag = new CompoundTag();
        tag.putFloat("Length", lengthScale);
        tag.putFloat("Lift", lift);
        tag.putFloat("Z", zDegrees);
        tag.putFloat("Offset", offset);
        tag.putFloat("HeightC", heightC);
        tag.putFloat("HeightM", heightM);
        tag.putInt("WeightFlags", flags);
        return tag;
    }

    public static HangerAdjustment load(CompoundTag tag) {
        if (!tag.contains("Length", Tag.TAG_ANY_NUMERIC) || !tag.contains("Lift", Tag.TAG_ANY_NUMERIC)
                || !tag.contains("Z", Tag.TAG_ANY_NUMERIC)) return IDENTITY;
        try { return new HangerAdjustment(tag.getFloat("Length"), tag.getFloat("Lift"), tag.getFloat("Z"), tag.getFloat("Offset"),
                tag.contains("HeightC") ? tag.getFloat("HeightC") : 1,
                tag.contains("HeightM") ? tag.getFloat("HeightM") : 1,
                tag.contains("WeightFlags") ? tag.getInt("WeightFlags") : DEFAULT_FLAGS); }
        catch (IllegalArgumentException invalid) { return IDENTITY; }
    }
}
