package cn.kycraft.kuayue.overhead_line.block.support;

import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;

import java.util.Objects;

/** One adjustment per hanger arm. Single-arm supports keep arm 1 at ZERO. */
public record OverheadSupportAdjustments(OverheadSupportAdjustment arm0, OverheadSupportAdjustment arm1) {
    public static final String PRIMARY_KEY = "SupportAdjustment";
    public static final String SECONDARY_KEY = "SupportAdjustmentSecondary";
    public static final OverheadSupportAdjustments ZERO =
            new OverheadSupportAdjustments(OverheadSupportAdjustment.ZERO, OverheadSupportAdjustment.ZERO);

    public OverheadSupportAdjustments {
        Objects.requireNonNull(arm0, "arm0");
        Objects.requireNonNull(arm1, "arm1");
    }

    public static OverheadSupportAdjustments of(OverheadSupportAdjustment arm0) {
        return new OverheadSupportAdjustments(Objects.requireNonNull(arm0, "arm0"), OverheadSupportAdjustment.ZERO);
    }

    /** Arm 0 is the left hanger (local -Z), arm 1 the right hanger (local +Z). */
    public OverheadSupportAdjustment arm(int index) {
        return switch (index) {
            case 0 -> arm0;
            case 1 -> arm1;
            default -> throw new IndexOutOfBoundsException("Unknown support hanger " + index);
        };
    }

    public OverheadSupportAdjustments withArm(int index, OverheadSupportAdjustment value) {
        Objects.requireNonNull(value, "value");
        return switch (index) {
            case 0 -> new OverheadSupportAdjustments(value, arm1);
            case 1 -> new OverheadSupportAdjustments(arm0, value);
            default -> throw new IndexOutOfBoundsException("Unknown support hanger " + index);
        };
    }

    /**
     * Writes the legacy 8-key primary compound under {@code SupportAdjustment}; composite supports
     * additionally write their second hanger under {@code SupportAdjustmentSecondary}.
     */
    public void saveInto(CompoundTag tag, OverheadSupportType type) {
        Objects.requireNonNull(tag, "tag");
        tag.put(PRIMARY_KEY, arm0.save());
        if (type != null && type.isComposite()) tag.put(SECONDARY_KEY, arm1.save());
    }

    /**
     * Reads old single-hanger saves unchanged. A missing secondary compound means the second
     * hanger is at ZERO; each hanger is validated against its own rig envelope.
     */
    public static OverheadSupportAdjustments loadFrom(CompoundTag tag, OverheadSupportType type) {
        Objects.requireNonNull(tag, "tag");
        if (type == null) return ZERO;
        if (tag.contains(PRIMARY_KEY) && !tag.contains(PRIMARY_KEY, Tag.TAG_COMPOUND)) return ZERO;
        CompoundTag primary = tag.getCompound(PRIMARY_KEY);
        if (!type.isComposite())
            return new OverheadSupportAdjustments(
                    OverheadSupportAdjustment.load(primary, type), OverheadSupportAdjustment.ZERO);
        var first = OverheadSupportAdjustment.load(primary, type.arm(0).rigType());
        var second = tag.contains(SECONDARY_KEY, Tag.TAG_COMPOUND)
                ? OverheadSupportAdjustment.load(tag.getCompound(SECONDARY_KEY), type.arm(1).rigType())
                : OverheadSupportAdjustment.ZERO;
        return new OverheadSupportAdjustments(first, second);
    }
}
