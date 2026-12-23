package cn.kycraft.kuayue.interlocking.survey;

import static cn.kycraft.kuayue.interlocking.survey.SurveyDocument.*;

import static org.junit.jupiter.api.Assertions.*;

import net.minecraft.world.phys.Vec3;

import org.junit.jupiter.api.Test;

import java.util.HashMap;
import java.util.List;
import java.util.UUID;

class SurveyValueTest {
    @Test
    void displayedMileageCanBeEnteredAgainOnEitherSideOfZero() {
        for (long value : new long[] {-1_123_456, -15_000, -1, 0, 1, 15_000, 1_123_456})
            assertEquals(value, PaperMileage.parseMileage(PaperMileage.format(value)));
        assertNull(PaperMileage.parseMileage("K1+-001"));
    }

    @Test
    void returnedVisitCannotChangeItsIdentityOrSource() {
        var document = new SurveyDocument();
        document.id = UUID.randomUUID();
        var route = new Route(new RouteService(UUID.randomUUID(), RouteService.Direction.DOWN, 0));
        var visit = new PaperNetwork.Visit(new StationSheet(document), route);
        var index = new HashMap<PaperNetwork.Visit, String>();
        index.put(visit, "connected");
        route.id = UUID.randomUUID();
        visit.route().id = UUID.randomUUID();
        visit.sheet().document.id = UUID.randomUUID();
        assertEquals("connected", index.get(visit));
        assertNotEquals(route.id, visit.route().id);
        assertEquals(document.id, visit.sheet().id());
    }

    @Test
    void restoringAutomaticDiscardsBothAdoptedAndDraftRoute() {
        var route = new Route(new RouteService(UUID.randomUUID(), RouteService.Direction.DOWN, 0));
        route.adopted = new RoutePlan();
        route.draft = new RouteDraft();
        route.draft.preview = List.of(new SurveyRails.Leg("r", 0, 1));
        var mark = new MileageMark();
        route.mileage.add(mark);
        RouteEdits.automatic(route);
        assertNull(route.adopted);
        assertNull(route.draft);
        assertEquals(List.of(mark), route.mileage);
        assertEquals(RouteService.Direction.DOWN, route.service.direction());
    }

    @Test
    void nativeSignalSidesSurviveSnapshotRoundTrip() {
        var point = new SurveyRails.Point("test", 1, Vec3.ZERO);
        var block = new SurveyRails.Gate(point, true, SurveyRails.SignalKind.BLOCK);
        var chain = new SurveyRails.Gate(point, false, SurveyRails.SignalKind.CHAIN);
        var map = new SurveyRails(List.of(), List.of(block, chain), java.util.Set.of());
        var restored = SurveyDocumentCodec.rails(SurveyDocumentCodec.rails(map));
        assertEquals(List.of(block, chain), restored.gates);
        assertFalse(block.entry());
        assertFalse(chain.exit());
        assertEquals("BLOCK", SurveyDocumentCodec.gate(block).getString("Kind"));
    }

    @Test
    void playerNameAndColorDoNotTurnALabelIntoAChainBreak() {
        var label =
                new PaperDiagram.Caption(
                        Vec3.ZERO, "A | B进站 / 站界", 0xffaaaa, PaperDiagram.LabelKind.TRACK);
        assertNull(label.beforeBreak());
        assertEquals(PaperDiagram.LabelKind.TRACK, label.kind());
        assertFalse(label.priority());
    }
}
