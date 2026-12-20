package cn.kycraft.kuayue.driving.data;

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

    void validateCard();

    List<WorkFiles.Entry> cardFiles() throws IOException;

    Optional<WorkFiles.Entry> readCard(String name) throws IOException;

    void writeCard(WorkFiles.Entry file) throws IOException;

    void deleteCard(String name) throws IOException;

    void eraseCard() throws IOException;

    long cardSize() throws IOException;
}
