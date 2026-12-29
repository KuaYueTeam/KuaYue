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
        for (var plan : List.of(network.plan(), LkjJourneyPlan.review(proposals, List.of(), null),
                LkjJourneyPlan.review(List.of(), List.of(turn), id), LkjJourneyPlan.EMPTY)) {
            var tag = new CompoundTag();
            JourneyPlanCodec.write(tag, plan);
            assertEquals(plan, JourneyPlanCodec.read(tag));
            assertEquals(plan == LkjJourneyPlan.EMPTY, tag.isEmpty());
        }
    }
}
