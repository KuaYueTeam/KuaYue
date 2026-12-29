package cn.kycraft.kuayue.driving.workspace;

import static org.junit.jupiter.api.Assertions.*;

import cn.kycraft.kuayue.driving.data.*;
import cn.kycraft.kuayue.driving.survey.LkjJourneyPlan;
import cn.kycraft.kuayue.interlocking.survey.SurveyFixtures;
import net.minecraft.nbt.CompoundTag;
import org.junit.jupiter.api.Test;

import java.util.*;

class LkjJourneyPlanCodecTest {
    @Test
    void mapAndReviewRoundTripWithoutTransmittingTheAtlas() {
        var project = LkjData.Project.empty("网络").withLibrary(SurveyFixtures.papers(true).stream()
                .map(LkjSurveyData.Drawing::new).toList());
        var proposals = LkjJourneyPlan.complete(project);
        var created = LkjJourneyPlan.append(project, proposals.subList(0, 1));
        var network = LkjJourneyPlan.network(created);
        var id = created.journeys().getFirst().id();
        var turn = new LkjJourneyPlan.Turn(UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID(), 9);
        for (var plan : List.of(network.plan(), cn.kycraft.kuayue.driving.survey.LkjLineMap.view(created,
                created.journeys().getFirst().downRouteId()), LkjJourneyPlan.review(proposals, List.of(), null),
                LkjJourneyPlan.review(List.of(), List.of(turn), id),
                LkjJourneyPlan.reviewSignals(List.of(
                        new LkjSurveyRefresh.Conflict(id, "甲", 77, LkjData.SignalKind.BLOCK, "3", null, null),
                        new LkjSurveyRefresh.Conflict(id, "乙", 45, LkjData.SignalKind.EXIT, "4", LkjData.SignalKind.BLOCK, "9"))),
                LkjJourneyPlan.EMPTY)) {
            var tag = new CompoundTag();
            JourneyPlanCodec.write(tag, plan);
            assertEquals(plan, JourneyPlanCodec.read(tag));
            assertEquals(plan == LkjJourneyPlan.EMPTY, tag.isEmpty());
        }
    }
}
