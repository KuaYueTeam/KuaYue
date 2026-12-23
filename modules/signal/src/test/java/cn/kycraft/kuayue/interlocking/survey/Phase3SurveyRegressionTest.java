package cn.kycraft.kuayue.interlocking.survey;

import static cn.kycraft.kuayue.interlocking.survey.SurveyDocument.*;
import static cn.kycraft.kuayue.interlocking.survey.SurveyRails.*;
import static org.junit.jupiter.api.Assertions.*;

import net.minecraft.world.phys.Vec3;

import org.junit.jupiter.api.Test;

import java.lang.reflect.Modifier;
import java.util.*;

class Phase3SurveyRegressionTest {
    private static Rail rail(String edge, String a, String b, Vec3 start, Vec3 end) {
        return new Rail(edge, a, b, 0, start.distanceTo(end), List.of(start, end));
    }

    @Test
    void savedIntervalRoutesAssignsDistinctDocumentIdsPerRoute() {
        var docs = SurveyFixtures.papers(false);
        var line = docs.getFirst().lines().getFirst().id();
        // Add a second route (pass=1) on both station sheets sharing the same interval
        for (var doc : docs) {
            if (doc.stationId() == null) continue;
            var base = doc.routes().stream().filter(r -> r.service().direction() == RouteService.Direction.DOWN).findFirst().orElseThrow();
            var second = new Route(new RouteService(line, RouteService.Direction.DOWN, 1));
            second.adopted = base.adopted.copy();
            doc.routes.add(second);
        }

        var parts = SavedIntervalRoutes.parts(docs);
        var intervalParts =
                parts.stream()
                        .filter(p -> p.document().stationId() == null && p.source().service().direction() == RouteService.Direction.DOWN)
                        .toList();
        assertEquals(2, intervalParts.size());
        assertNotEquals(
                intervalParts.get(0).document().id(),
                intervalParts.get(1).document().id());
    }

    @Test
    void proposeTreatsExplicitReversalAtVisitedPointSeparatelyFromOtherPass() throws Exception {
        var e1 = rail("e1", "a", "j", new Vec3(0, 64, 0), new Vec3(10, 64, 0));
        var e2 = rail("e2", "j", "b", new Vec3(10, 64, 0), new Vec3(20, 64, 0));
        var map =
                new SurveyRails(
                        List.of(e1, e2),
                        List.of(
                                new Gate(e1.point(0), true, SignalKind.ENTRY),
                                new Gate(e2.point(10), false, SignalKind.ENTRY)),
                        Set.of("e1+>e2+", "e2->e1-"));
        var sheet = new StationSheet();
        sheet.document.map = map;

        var choices = new RouteChoices();
        choices.start = new Waypoint(e1.point(0));
        choices.end = new Waypoint(e2.point(10));
        var wp1 = new Waypoint(e1.point(5));
        var wp2 = new Waypoint(e2.point(5));
        wp2.reverse = true;
        var wp3Reverse = new Waypoint(e1.point(5));
        wp3Reverse.reverse = true;
        var wp4 = new Waypoint(e2.point(8));
        choices.via.addAll(List.of(wp1, wp2, wp3Reverse, wp4));

        var method =
                StationSheet.class.getDeclaredMethod("propose", SurveyRails.class, RouteChoices.class);
        method.setAccessible(true);
        @SuppressWarnings("unchecked")
        var legs = (List<Leg>) method.invoke(sheet, map, choices);
        assertFalse(legs.isEmpty());
        // First leg should continue past e1(5) -> e2(5) before reversing at wp2, then reverse again at wp3Reverse
        assertTrue(legs.stream().anyMatch(l -> l.edge().equals("e2") && l.to() < l.from()));
    }

    @Test
    void paperMenuHasNoClientOnlyTypesInServerCreateUi() throws Exception {
        var bytes =
                Objects.requireNonNull(
                                PaperMenu.class.getResourceAsStream("PaperMenu.class"),
                                "PaperMenu.class resource")
                        .readAllBytes();
        var bytecode = new String(bytes, java.nio.charset.StandardCharsets.ISO_8859_1);
        assertFalse(bytecode.contains("net/minecraft/client/"), "PaperMenu must not reference Minecraft client classes");
        assertFalse(bytecode.contains("PaperLayout"), "PaperMenu must not directly reference PaperLayout");
        assertFalse(bytecode.contains("AtlasPrintLayout"), "PaperMenu must not directly reference AtlasPrintLayout");
    }
}
