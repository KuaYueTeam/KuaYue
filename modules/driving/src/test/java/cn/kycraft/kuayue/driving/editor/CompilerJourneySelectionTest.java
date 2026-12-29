package cn.kycraft.kuayue.driving.editor;

import static cn.kycraft.kuayue.driving.data.LkjData.LineDirection.*;
import static cn.kycraft.kuayue.driving.editor.CompilerJourneySelection.Tool.*;
import static org.junit.jupiter.api.Assertions.*;

import cn.kycraft.kuayue.driving.data.*;
import cn.kycraft.kuayue.driving.data.LkjData.Project;
import cn.kycraft.kuayue.driving.survey.*;
import cn.kycraft.kuayue.interlocking.survey.*;
import org.junit.jupiter.api.Test;

import java.util.*;

class CompilerJourneySelectionTest {
    private Project library(List<SurveyDocument> docs) {
        return Project.empty("路网").withLibrary(docs.stream().map(LkjSurveyData.Drawing::new).toList());
    }

    @Test
    void offerOnlyTheFullPairAndAllowChangingBothEndsOfAnExistingJourney() {
        var docs = LkjSurveyImportTest.papers(4);
        var project = library(docs);
        var options = LkjJourneyPlan.complete(project);
        assertEquals(1, options.size());
        assertTrue(options.getFirst().checked());
        var created = LkjJourneyPlan.append(project, options);
        assertTrue(LkjJourneyPlan.complete(created).isEmpty());
        var network = LkjJourneyPlan.network(created);
        assertEquals(12, network.options().size());
        assertEquals(4, network.plan().map().stations().size());
        var normal = created.journeys().getFirst();
        var reverse = created.journeys().getLast();
        var draft = new CompilerJourneySelection(created, reverse.id(), network.options(), network.plan());
        assertEquals(normal.id(), draft.normal);
        assertEquals(options.getFirst().pair().up(), draft.choice(UP));
        assertTrue(draft.ready());
        draft.tool = START;
        draft.pick(docs.get(2).stationId());
        draft.tool = END;
        draft.pick(docs.get(1).stationId());
        assertTrue(draft.ready());
        var shorter = LkjSurveyImport.refresh(created, draft.choice(UP), draft.choice(DOWN), draft.normal);
        assertEquals(created.journeys(), shorter.journeys());
        assertEquals(200, shorter.route(normal.downRouteId()).orElseThrow().length());
        assertEquals(docs.get(2).stationId(), shorter.route(normal.upRouteId()).orElseThrow().startStationId());
        assertEquals(docs.get(1).stationId(), shorter.route(reverse.upRouteId()).orElseThrow().endStationId());
        assertEquals(2, shorter.survey().snapshots().getFirst().drawings().size());
        draft.restore();
        assertEquals(docs.getLast().stationId(), draft.start);
        draft.clear();
        draft.pick(docs.getFirst().stationId());
        draft.pick(docs.get(1).stationId());
        assertEquals(docs.get(1).stationId(), draft.start);
        assertTrue(draft.ready());
        var added = LkjSurveyImport.append(created, draft.choice(UP), draft.choice(DOWN), "短交路");
        assertEquals(4, added.journeys().size());
        assertTrue(LkjJourneyPlan.complete(added).isEmpty());
    }

    @Test
    void comparisonUsesTheOriginalDrawingsEvenWhenTheLibraryDropsTheTerminal() {
        var docs = LkjSurveyImportTest.papers(3);
        var project = library(docs);
        var full = LkjJourneyPlan.append(project, LkjJourneyPlan.complete(project));
        var normal = full.journeys().getFirst();
        var reduced = full.withLibrary(full.survey().library().subList(0, 2));
        var network = LkjJourneyPlan.network(reduced, normal.id());
        assertEquals(1, network.options().size(), "删去唯一的上行标定图后，不得把未定行别当成下行");
        var draft = new CompilerJourneySelection(reduced, normal.id(), network.options(), network.plan());
        assertFalse(draft.ready());
        draft.compare = true;
        assertEquals(Set.of(normal.upRouteId()), draft.colors().keySet());
        assertEquals(450, full.route(normal.upRouteId()).orElseThrow().length());
        assertEquals(300, network.plan().map().strokes().stream()
                .filter(s -> normal.upRouteId().equals(s.visit()))
                .flatMap(s -> s.points().stream()).mapToDouble(p -> p.x).max().orElseThrow());
        assertEquals(2, network.plan().map().stations().size());
        assertTrue(LkjJourneyPlan.network(reduced).plan().map().strokes().stream()
                .noneMatch(s -> normal.upRouteId().equals(s.visit())));
    }

    @Test
    void viaFiltersOneDirectionInTravelOrderAndCanBeRemoved() {
        var docs = LkjSurveyImportTest.papers(4);
        var p = library(docs);
        var network = LkjJourneyPlan.network(p);
        var draft = new CompilerJourneySelection(p, null, network.options(), network.plan());
        draft.pick(docs.getLast().stationId());
        draft.pick(docs.getFirst().stationId());
        assertEquals(VIA, draft.tool);
        draft.pick(docs.get(1).stationId());
        assertTrue(draft.ready());
        assertEquals(0xffda38, draft.colors().get(docs.get(1).stationId()));
        draft.pick(docs.get(2).stationId());
        assertFalse(draft.ready());
        assertNotNull(draft.choice(DOWN));
        draft.pick(docs.get(1).stationId());
        assertTrue(draft.ready());
        draft.direction = DOWN;
        assertTrue(draft.via().isEmpty());
    }

    @Test
    void detoursNeedAnExplicitChoiceAndRemovedPathsAreNeverSilentlyReplaced() {
        var docs = SurveyFixtures.papers(true);
        var project = library(docs);
        var options = LkjJourneyPlan.complete(project);
        assertTrue(options.size() > 1);
        assertTrue(options.stream().noneMatch(LkjJourneyPlan.Proposal::checked));
        var network = LkjJourneyPlan.network(project);
        var draft = new CompilerJourneySelection(project, null, network.options(), network.plan());
        draft.pick(docs.get(0).stationId());
        draft.pick(docs.get(1).stationId());
        assertFalse(draft.ready());
        for (var d : List.of(UP, DOWN)) draft.choose(d, draft.paths(d).getLast().id());
        assertTrue(draft.ready());
        var added = LkjSurveyImport.append(project, draft.choice(UP), draft.choice(DOWN), "绕行");
        var current = LkjJourneyPlan.network(added);
        var id = added.journeys().getFirst().id();
        var restored = new CompilerJourneySelection(added, id, current.options(), current.plan());
        assertEquals(draft.choice(DOWN), restored.choice(DOWN));
        var missing = new CompilerJourneySelection(added, id, current.options().stream()
                .filter(o -> !o.id().equals(draft.choice(DOWN))).toList(), current.plan());
        assertFalse(missing.ready());
    }
}
