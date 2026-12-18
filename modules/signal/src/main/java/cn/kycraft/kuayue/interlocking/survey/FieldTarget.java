package cn.kycraft.kuayue.interlocking.survey;

import net.minecraft.core.BlockPos;

/** Server-validated context of one field menu; never part of the editable drawing. */
record FieldTarget(
        RailRef reference,
        SurveyRails.Point point,
        BlockPos mast,
        String kind,
        StationSheet.Mode mode) {
    FieldTarget {
        if (mast != null) mast = mast.immutable();
    }
}
