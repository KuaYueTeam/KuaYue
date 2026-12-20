package cn.kycraft.kuayue.driving.survey;

import cn.kycraft.kuayue.driving.data.LkjData;
import cn.kycraft.kuayue.interlocking.survey.SurveyDocument;
import java.util.*;

/** Package-private compiler checks without expanding the production API. */
public final class LkjImportTestAccess {
    public static LkjData.Project extract(LkjData.Project project, List<SurveyDocument> documents,
            Set<UUID> selected) {
        return LkjSurveyImport.extract(project, documents, selected);
    }
    public static List<LkjData.Curve> representativeCurves(List<LkjData.Curve> samples) {
        return LkjSurveyImport.representativeCurves(samples);
    }
}
