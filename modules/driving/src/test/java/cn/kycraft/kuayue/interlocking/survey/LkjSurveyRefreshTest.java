package cn.kycraft.kuayue.interlocking.survey;

import static cn.kycraft.kuayue.driving.data.LkjData.*;
import static cn.kycraft.kuayue.driving.data.LkjProjectEdits.Kind.*;
import static cn.kycraft.kuayue.interlocking.survey.LkjSurveyImportTest.*;
import static org.junit.jupiter.api.Assertions.*;

import cn.kycraft.kuayue.driving.LkjRuntime;
import cn.kycraft.kuayue.driving.data.*;
import cn.kycraft.kuayue.driving.survey.*;
import java.util.*;
import org.junit.jupiter.api.Test;

class LkjSurveyRefreshTest {
    private static Route down(Project p) {
        return p.route(p.journeys().getFirst().downRouteId()).orElseThrow();
    }

    private static LkjSurveyRefresh review(Project p, List<SurveyDocument> docs) {
        var next = reviewed(p, docs);
        var id = next.journeys().getFirst().id();
        var pair = LkjJourneyPlan.network(next).plan().adopted().get(id);
        return LkjSurveyImport.review(next, pair.up(), pair.down(), id);
    }

    private static Project manual(Project p, String name) {
        return LkjProjectEdits.edit(p, down(p).id(), SIGNAL, -1,
                Map.of("number", name, "direction", "FORWARD", "kind", "BLOCK", "at", "60", "station", "", "automatic", "false", "huAdvance", "DEFAULT"));
    }

    private static Signal signal(Project project, String name) {
        return down(project).signals().stream().filter(s -> s.number().equals(name)).findFirst().orElseThrow();
    }

    private static void block(SurveyDocument sheet, UUID equipment, double at, String number) {
        var gates = new ArrayList<>(sheet.map.gates);
        gates.removeIf(g -> g.id().equals(equipment));
        gates.add(new SurveyRails.Gate(sheet.map.rails.getFirst().point(at), true,
                SurveyRails.SignalKind.BLOCK, equipment, number));
        sheet.map = new SurveyRails(sheet.map.rails, gates, sheet.map.turns);
    }

    @Test
    void enablingOneRouteFollowsItsResurveyedSignalWithoutFreezingItsNameOrEnablingOtherRoutes()
            throws Exception {
        var docs = papers();
        var p = append(Project.empty("测试"), docs);
        var old = signal(p, "T0");
        var route = down(p);
        int index = route.signals().indexOf(old);
        var row = LkjProjectEdits.rows(p, route.id()).stream()
                .filter(r -> r.kind() == SIGNAL && r.index() == index).findFirst().orElseThrow();
        var fields = LkjRecordSchema.displayFields(SIGNAL, row.values());
        fields.put("automatic", "true");
        fields.put("huAdvance", "DENY");
        var enabled = LkjProjectEdits.edit(p, route.id(), SIGNAL, index, fields);
        block(docs.getFirst(), old.sourceSignalId(), 58, "新T0");
        var next = review(LkjDataCodec.decodeProject(LkjDataCodec.encodeProject(enabled)), docs).apply(List.of());
        assertEquals(58, signal(next, "新T0").at());
        var points = down(next).corrections();
        assertEquals(1, points.size());
        assertTrue(points.getFirst().automatic());
        assertEquals(58, points.getFirst().at());
        assertEquals(old.id(), points.getFirst().signalId());
        assertEquals(HuAdvance.DENY, signal(next, "新T0").huAdvance());
        assertTrue(next.routes().stream().filter(r -> !r.id().equals(route.id()))
                .flatMap(r -> r.signals().stream()).allMatch(s -> s.huAdvance() == HuAdvance.DEFAULT));
        assertTrue(next.routes().stream().filter(r -> !r.id().equals(route.id()))
                .allMatch(r -> r.corrections().isEmpty()));
    }

    @Test
    void uniqueManualMatchKeepsRecordIdentityAndThenFollowsTheFieldDevice() throws Exception {
        var docs = papers();
        var p = manual(append(Project.empty("测试"), docs), "T");
        var manual = signal(p, "T");
        assertNull(manual.sourceSignalId());
        var device = UUID.randomUUID();
        block(docs.getFirst(), device, 60, "T");
        var merged = review(p, docs).apply(List.of());
        assertEquals(down(p).signals().size(), down(merged).signals().size());
        assertEquals(manual.id(), signal(merged, "T").id());
        assertEquals(device, signal(merged, "T").sourceSignalId());
        var reopened = LkjDataCodec.decodeProject(LkjDataCodec.encodeProject(merged));
        block(docs.getFirst(), device, 65, "TT");
        var changed = review(reopened, docs).apply(List.of());
        assertEquals(65, signal(changed, "TT").at());
        assertEquals(manual.id(), signal(changed, "TT").id());
        var runtime = new LkjRuntime(new LoadedData(changed.id(), changed.stations(), changed.routes(), changed.journeys()));
        int station = changed.stations().stream().filter(s -> s.id().equals(down(changed).startStationId()))
                .findFirst().orElseThrow().number();
        assertTrue(runtime.configure(down(changed).number(), station, 10, LineDirection.DOWN).accepted());
        assertTrue(runtime.signal(device, true, true).accepted());
        assertTrue(runtime.redSignals().contains(manual.id()));
        assertTrue(runtime.signal(device, false, true).accepted());
        assertTrue(runtime.redSignals().isEmpty());
    }

    @Test
    void oppositeFacingDevicesOrMatchingNumbersElsewhereAreIndependent() {
        var docs = papers();
        var p = manual(append(Project.empty("测试"), docs), "T");
        var sheet = docs.getFirst();
        var gates = new ArrayList<>(sheet.map.gates);
        gates.add(new SurveyRails.Gate(sheet.map.rails.getFirst().point(60), false,
                SurveyRails.SignalKind.BLOCK, UUID.randomUUID(), "T"));
        sheet.map = new SurveyRails(sheet.map.rails, gates, sheet.map.turns);
        block(sheet, UUID.randomUUID(), 63, "T");
        var result = review(p, docs).apply(List.of());
        var candidates = down(result).signals().stream().filter(s -> s.number().equals("T")).toList();
        assertEquals(3, candidates.size());
        assertTrue(candidates.contains(signal(p, "T")));
        assertEquals(2, candidates.stream().filter(s -> s.sourceSignalId() != null).count());
    }

    @Test
    void attributeConflictAndRemovalBothRequireADecision() {
        var docs = papers();
        var p = manual(append(Project.empty("测试"), docs), "人工");
        var device = UUID.randomUUID();
        block(docs.getFirst(), device, 60, "现场");
        var update = review(p, docs);
        assertEquals(1, update.conflicts().size());
        assertEquals("现场", update.conflicts().getFirst().replacement());
        assertThrows(IllegalArgumentException.class, () -> update.apply(List.of()));
        assertEquals(signal(p, "人工").id(), signal(update.apply(List.of(true)), "现场").id());
        var kept = update.apply(List.of(false));
        assertEquals(device, signal(kept, "人工").sourceSignalId());
        block(docs.getFirst(), device, 62, "现场");
        var moved = review(kept, docs).apply(List.of());
        assertEquals(62, signal(moved, "人工").at());
        removeBlock(docs.getFirst());
        var removed = review(moved, docs);
        assertEquals(2, removed.conflicts().size());
        assertTrue(removed.conflicts().stream().allMatch(c -> c.replacement() == null));
        var preserved = removed.apply(List.of(false, false));
        assertNull(signal(preserved, "人工").sourceSignalId());
        assertNull(signal(preserved, "T0").sourceSignalId());
        assertTrue(review(preserved, docs).conflicts().isEmpty());
        assertEquals(down(p).signals().size() - 2, down(removed.apply(List.of(true, true))).signals().size());
    }

    @Test
    void extendAtTheBeginningMovesOnlyEditedRowsAndKeepsTheirPhysicalPositions() throws Exception {
        var docs = papers(3);
        var all = reviewed(Project.empty("测试"), docs);
        var shortPair = LkjSurveyImport.options(docs).stream().filter(o ->
                Set.of(docs.get(1).stationId(), docs.get(2).stationId())
                        .equals(Set.of(o.startStationId(), o.endStationId()))).toList();
        var up = shortPair.stream().filter(o -> o.direction() == LineDirection.UP).findFirst().orElseThrow();
        var down = shortPair.stream().filter(o -> o.direction() == LineDirection.DOWN).findFirst().orElseThrow();
        var p = manual(LkjSurveyImport.append(all, up.id(), down.id(), "乙丙"), "T");
        var id = down(p).id();
        p = LkjProjectEdits.edit(p, id, LIMIT, -1, Map.of("from", "0", "to", "95", "kmh", "55"));
        p = LkjProjectEdits.edit(p, id, GRADE, -1, Map.of("from", "3", "to", "120", "perMille", "6"));
        p = LkjProjectEdits.edit(p, id, CURVE, -1, Map.of("from", "60", "to", "88", "radius", "600", "right", "true"));
        p = LkjProjectEdits.edit(p, id, FACILITY, -1, Map.of("from", "90", "to", "160", "kind", "TUNNEL", "name", "隧道"));
        p = LkjProjectEdits.edit(p, id, FACILITY, -1, Map.of("from", "99", "to", "99", "kind", "CROSSING", "name", "道口"));
        var reopened = LkjDataCodec.decodeProject(LkjDataCodec.encodeProject(p));
        var pair = LkjJourneyPlan.complete(reopened).getFirst().pair();
        var full = LkjSurveyImport.refresh(reopened, pair.up(), pair.down(), p.journeys().getFirst().id());
        assertEquals(id, down(full).id());
        assertEquals(300, down(full).length());
        assertEquals(160, signal(full, "T").at());
        assertEquals(List.of(new SpeedLimit(100, 195, 55)), down(full).limits());
        assertEquals(List.of(new Grade(103, 220, 6)), down(full).grades());
        assertEquals(160, down(full).curves().getFirst().from());
        assertEquals(188, down(full).curves().getFirst().to());
        assertEquals(190, down(full).facilities().getFirst().from());
        assertEquals(260, down(full).facilities().getFirst().to());
        assertEquals(199, down(full).facilities().getLast().from());
        var repeated = review(full, docs).apply(List.of());
        assertEquals(down(full), down(repeated));
        var edited = manual(full, "T首站");
        var error = assertThrows(IllegalArgumentException.class, () ->
                LkjSurveyImport.refresh(edited, up.id(), down.id(), edited.journeys().getFirst().id()));
        assertTrue(error.getMessage().contains("重新定位"), error.getMessage());
    }

    @Test
    void inboundReferencesFollowTheTargetEvenWhenTheOriginKeepsItsOwnDrawing() throws Exception {
        var docs = papers();
        var p = append(append(Project.empty("测试"), docs), docs);
        var journey = p.journeys().get(2);
        var owner = p.route(journey.downRouteId()).orElseThrow();
        var point = signal(p, "T0");
        var choice = new Choice(UUID.randomUUID(), 0, "T0", down(p).id(), point.at(), Direction.FORWARD, point.id());
        var connection = new Connection(UUID.randomUUID(), null, null, ChoiceKind.TRANSFER, choice.id(),
                List.of(choice), Direction.FORWARD);
        var routes = new ArrayList<>(p.routes());
        routes.set(routes.indexOf(owner), owner.withConnections(List.of(connection)));
        var linked = new Project(p.id(), p.name(), p.outputDirectory(), p.stations(), routes, p.journeys(),
                p.surveyEdits(), p.survey());
        block(docs.getFirst(), point.sourceSignalId(), 58, "T0");
        var result = review(LkjDataCodec.decodeProject(LkjDataCodec.encodeProject(linked)), docs).apply(List.of());
        assertEquals(58, signal(result, "T0").at());
        var other = result.route(owner.id()).orElseThrow();
        assertEquals(owner.signals(), other.signals());
        assertEquals(linked.survey().path(owner.id()), result.survey().path(owner.id()));
        assertEquals(58, other.connections().getFirst().choices().getFirst().entryAt());
        removeBlock(docs.getFirst());
        var missing = review(result, docs);
        var invalid = assertThrows(IllegalArgumentException.class, () -> missing.apply(List.of(true)));
        assertTrue(invalid.getMessage().contains("引用"), invalid.getMessage());
        assertNull(signal(missing.apply(List.of(false)), "T0").sourceSignalId());
    }
}
