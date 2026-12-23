package cn.kycraft.kuayue.interlocking.survey;

import static cn.kycraft.kuayue.interlocking.survey.SurveyDocument.*;
import static cn.kycraft.kuayue.interlocking.survey.SurveyRails.*;
import static org.junit.jupiter.api.Assertions.*;
import java.util.*;
import org.junit.jupiter.api.Test;

class SurveyRoutesTest {
    @Test
    void alternateRouteDoesNotChangeSavedOrCallerOwnedRoute() {
        var source = SurveyFixtures.papers(false).getFirst();
        var before = source.copy();
        var route = source.routes().getFirst();
        var id = UUID.randomUUID();
        var path = List.of(new Leg("alternate", 0, 25));
        var alternative = SurveyRoutes.withAlternative(source, route, id, path);
        assertEquals(before, source);
        assertEquals(before.routes().getFirst(), route);
        assertEquals(before.routes().size() + 1, alternative.routes().size());
        assertEquals(path, alternative.routes().getLast().path());
        assertEquals(id, alternative.routes().getLast().id());
        assertThrows(UnsupportedOperationException.class,
                () -> alternative.routes().getLast().path().clear());
    }

    @Test
    void publicWaypointsAreDetachedWhileInternalEditsRetainTheirReferences() {
        var source = SurveyFixtures.papers(false).getFirst();
        var route = source.routes.getFirst();
        var waypoint = new Waypoint(route.startPoint());
        waypoint.name = "Original";
        route.adopted.via.add(waypoint);
        var exposed = route.waypoints();
        exposed.getFirst().name = "Changed externally";
        assertEquals("Original", route.via().getFirst().name);
        route.via().getFirst().name = "Internal edit";
        assertEquals("Internal edit", route.waypoints().getFirst().name());
        assertThrows(UnsupportedOperationException.class, () -> exposed.clear());
    }

    @Test
    void intervalExpansionLeavesInputDocumentsUntouched() {
        var source = SurveyFixtures.papers(false);
        var before = source.stream().map(SurveyDocument::copy).toList();
        assertFalse(SavedIntervalRoutes.parts(source).isEmpty());
        assertEquals(before, source);
    }

    @Test
    void automaticRoutesCannotBeReplacedThroughTheReadOnlyAdapter() {
        var document = SurveyFixtures.document(UUID.randomUUID());
        var route = new Route(new RouteService(UUID.randomUUID(), RouteService.Direction.DOWN, 0));
        assertThrows(IllegalArgumentException.class, () -> SurveyRoutes.withAlternative(
                document, route, UUID.randomUUID(), List.of()));
    }
}
