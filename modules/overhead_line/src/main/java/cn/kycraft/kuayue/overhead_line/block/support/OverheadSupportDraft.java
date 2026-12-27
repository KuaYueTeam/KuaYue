package cn.kycraft.kuayue.overhead_line.block.support;

import java.util.Objects;

/**
 * Pure client edit state for one support. C/C2 keep two independent hanger drafts; switching the
 * edited hanger never discards the other hanger's values, and resets only touch the active one.
 */
public final class OverheadSupportDraft {
    private final OverheadSupportType type;
    private OverheadSupportAdjustment[] arms;
    private int activeArm;

    public OverheadSupportDraft(OverheadSupportType type, OverheadSupportAdjustments initial) {
        this.type = Objects.requireNonNull(type, "type");
        Objects.requireNonNull(initial, "initial");
        arms = new OverheadSupportAdjustment[]{initial.arm0(),
                type.isComposite() ? initial.arm1() : OverheadSupportAdjustment.ZERO};
        // The editor always opens on the left hanger.
        activeArm = OverheadSupportType.leftArm();
    }

    public OverheadSupportType type() { return type; }
    public boolean composite() { return type.isComposite(); }
    public int armCount() { return type.armCount(); }
    /** 0 = left hanger, 1 = right hanger. */
    public int activeArm() { return activeArm; }
    public OverheadSupportType activeRig() { return type.arm(activeArm).rigType(); }
    public OverheadSupportType rig(int arm) { return type.arm(arm).rigType(); }
    public OverheadSupportAdjustment armValues(int arm) { return arms[arm]; }
    public OverheadSupportAdjustment activeValues() { return arms[activeArm]; }
    public OverheadSupportAdjustments adjustments() {
        return new OverheadSupportAdjustments(arms[0], type.isComposite() ? arms[1] : OverheadSupportAdjustment.ZERO);
    }

    public void updateActive(OverheadSupportAdjustment value) {
        arms[activeArm] = Objects.requireNonNull(value, "value");
    }

    public void updateArm(int arm, OverheadSupportAdjustment value) {
        if (arm < 0 || arm >= armCount()) throw new IndexOutOfBoundsException("Unknown hanger " + arm);
        arms[arm] = Objects.requireNonNull(value, "value");
    }

    public void switchArm() {
        if (type.isComposite()) activeArm = activeArm == OverheadSupportType.leftArm()
                ? OverheadSupportType.rightArm() : OverheadSupportType.leftArm();
    }

    /** Zeroes one parameter of the currently edited hanger only. */
    public void resetActiveParameter(int parameter) {
        var values = arms[activeArm].values();
        values[parameter] = 0f;
        arms[activeArm] = OverheadSupportAdjustment.of(values);
    }

    /** Replaces both drafts, e.g. when applying a saved preference. */
    public void replace(OverheadSupportAdjustments values) {
        Objects.requireNonNull(values, "values");
        arms[0] = values.arm0();
        arms[1] = type.isComposite() ? values.arm1() : OverheadSupportAdjustment.ZERO;
    }
}
