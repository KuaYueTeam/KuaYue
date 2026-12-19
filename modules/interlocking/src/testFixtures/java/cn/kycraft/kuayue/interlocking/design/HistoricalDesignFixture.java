package cn.kycraft.kuayue.interlocking.design;

import cn.kycraft.kuayue.interlocking.survey.HistoricalSurveyFixture;

import com.google.gson.Gson;

import net.minecraft.nbt.*;

import java.nio.charset.StandardCharsets;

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
        var edits =
                new Gson()
                        .fromJson(
                                new String(root.getByteArray("Edits"), StandardCharsets.UTF_8),
                                InterlockingProject.Edits.class);
        return new InterlockingProject(sheets, edits);
    }
}
