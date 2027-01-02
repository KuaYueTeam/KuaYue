package cn.kycraft.kuayue.overhead_line.block.support;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class OverheadSupportDraftTest {
    private static OverheadSupportAdjustment values(float offsetX, float rotation) {
        return new OverheadSupportAdjustment(.1f, .1f, .02f, .02f, offsetX, 0, 0, rotation);
    }

    @Test
    void switchingHangersKeepsBothDraftsAndResetsOnlyActiveParameter() {
        var left = values(.2f, 10f);
        var right = values(-.3f, -20f);
        var draft = new OverheadSupportDraft(OverheadSupportType.C,
                new OverheadSupportAdjustments(left, right));
        assertEquals(OverheadSupportType.leftArm(), draft.activeArm(), "editor opens on the left hanger");
        assertEquals(left, draft.activeValues());
        assertEquals(OverheadSupportType.A2, draft.activeRig());

        draft.updateActive(values(.25f, 10f));
        draft.switchArm();
        assertEquals(OverheadSupportType.rightArm(), draft.activeArm());
        assertEquals(right, draft.activeValues());
        assertEquals(OverheadSupportType.A1, draft.activeRig());
        draft.updateActive(values(-.35f, -25f));
        draft.switchArm();
        assertEquals(OverheadSupportType.leftArm(), draft.activeArm());
        assertEquals(values(.25f, 10f), draft.activeValues(), "left draft survives the round trip");
        assertEquals(values(-.35f, -25f), draft.armValues(OverheadSupportType.rightArm()));

        draft.resetActiveParameter(0);
        assertEquals(0f, draft.activeValues().values()[0]);
        assertEquals(.25f, draft.armValues(0).values()[4]);
        assertEquals(values(-.35f, -25f), draft.armValues(1), "resetting left must not touch right");
        draft.switchArm();
        draft.resetActiveParameter(4);
        assertEquals(0f, draft.armValues(1).values()[4]);
        assertEquals(0f, draft.armValues(1).values()[5]);
        assertEquals(10f, draft.armValues(0).values()[7]);

        var pair = draft.adjustments();
        assertEquals(draft.armValues(0), pair.arm0());
        assertEquals(draft.armValues(1), pair.arm1());
    }

    @Test
    void preferenceReplaceAndSingleArmBehaviour() {
        var draft = new OverheadSupportDraft(OverheadSupportType.C,
                new OverheadSupportAdjustments(values(.2f, 60f), values(-.2f, -60f)));
        var saved = new OverheadSupportAdjustments(values(.3f, 30f), values(-.4f, 45f));
        draft.replace(saved);
        assertEquals(saved, draft.adjustments());
        draft.switchArm();
        assertEquals(saved.arm1(), draft.activeValues());
        assertEquals(OverheadSupportType.A1, draft.activeRig());

        var single = new OverheadSupportDraft(OverheadSupportType.A1,
                new OverheadSupportAdjustments(values(.2f, 5f), OverheadSupportAdjustment.ZERO));
        assertFalse(single.composite());
        single.switchArm();
        assertEquals(OverheadSupportType.leftArm(), single.activeArm());
        assertEquals(OverheadSupportAdjustment.ZERO, single.adjustments().arm1());
        single.resetActiveParameter(4);
        assertEquals(0f, single.activeValues().offsetX());
    }
}
