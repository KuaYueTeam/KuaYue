package cn.kycraft.kuayue.driving.data;

import static cn.kycraft.kuayue.driving.data.LkjData.*;

import java.util.HashSet;
import java.util.UUID;

/** All numbered journeys are compiled together. Unnumbered reverse drafts stay on the work disk. */
public final class LkjCompileScope {
    private LkjCompileScope() {}

    /** Leave references intact so a branch into a disabled journey fails validation. */
    public static Project prepare(Project project) {
        project = LkjStationTransfer.compile(project);
        var inactive = new HashSet<UUID>();
        for (var journey : project.journeys()) if (journey.inactive()) inactive.add(journey.id());
        if (inactive.isEmpty()) return project;
        return new Project(project.id(), project.name(), project.outputDirectory(), project.stations(),
                project.routes().stream().filter(r -> !inactive.contains(r.journeyId())).toList(),
                project.journeys().stream().filter(j -> !j.inactive()).toList(),
                project.surveyEdits(), project.survey());
    }
}
