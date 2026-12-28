package cn.kycraft.kuayue.interlocking.design;

import cn.kycraft.kuayue.interlocking.survey.HistoricalSurveyFixture;


import net.minecraft.nbt.*;


/**
 * Regression scenario data only. Deliberately excluded from the application and release archive.
 */
public final class HistoricalDesignFixture {
    private HistoricalDesignFixture() {}

    public static InterlockingProject read(CompoundTag root) {
        var sheets =
                root.getList("Survey", Tag.TAG_COMPOUND).stream()
                        .map(CompoundTag.class::cast)
                        .map(HistoricalSurveyFixture::read)
                        .toList();
        var edits = AuthoringCodec.edits(root.getCompound("Edits"));
        return new InterlockingProject(sheets, edits);
    }
}
