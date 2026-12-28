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
        // Fixtures predate the current schema; only the version stamp differs.
        var tag = root.getCompound("Edits");
        cn.kycraft.kuayue.storage.RailwayNbt.stamp(tag, AuthoringCodec.EDITS_VERSION);
        var edits = AuthoringCodec.edits(tag);
        return new InterlockingProject(sheets, edits);
    }
}
