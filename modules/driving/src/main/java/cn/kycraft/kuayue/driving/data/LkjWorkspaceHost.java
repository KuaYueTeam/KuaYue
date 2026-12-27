package cn.kycraft.kuayue.driving.data;

import cn.kycraft.kuayue.driving.card.DutyCard;
import cn.kycraft.kuayue.interlocking.survey.SurveyDocument;
import cn.kycraft.kuayue.storage.WorkFiles;
import cn.kycraft.kuayue.storage.WorkVolume;

import java.io.IOException;
import java.util.List;
import java.util.Optional;

/** Storage and bound media supplied by the device hosting a workspace. */
public interface LkjWorkspaceHost {
    WorkVolume volume();

    List<SurveyDocument> survey();

    default List<String> scans() throws IOException { return List.of(); }
    default String selectedScan() { return ""; }
    default void selectScan(String path) throws IOException { throw new IOException("没有测绘图纸"); }

    void validateCard();

    List<WorkFiles.Entry> cardFiles() throws IOException;

    Optional<WorkFiles.Entry> readCard(String name) throws IOException;

    void writeCard(WorkFiles.Entry file) throws IOException;

    void deleteCard(String name) throws IOException;

    /** Delete a deduplicated selection. File-backed hosts commit it in a single replacement. */
    default void deleteCardFiles(java.util.Set<String> selection) throws IOException {
        for (String name : selection) deleteCard(name);
    }

    default DutyCard readDuty() throws IOException {
        throw new IOException("无读卡器");
    }

    default void writeDuty(DutyCard duty) throws IOException {
        throw new IOException("无读卡器");
    }

    void eraseCard() throws IOException;

    long cardSize() throws IOException;
}
