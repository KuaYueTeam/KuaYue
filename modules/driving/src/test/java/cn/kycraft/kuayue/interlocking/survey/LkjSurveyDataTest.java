package cn.kycraft.kuayue.interlocking.survey;

import static cn.kycraft.kuayue.driving.data.LkjData.*;
import static cn.kycraft.kuayue.interlocking.survey.LkjSurveyImportTest.append;
import static cn.kycraft.kuayue.interlocking.survey.LkjSurveyImportTest.reviewed;
import static org.junit.jupiter.api.Assertions.*;

import cn.kycraft.kuayue.driving.data.*;
import cn.kycraft.kuayue.driving.survey.LkjSurveyImport;
import cn.kycraft.kuayue.storage.PathWorkVolume;
import net.minecraft.nbt.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.util.*;

class LkjSurveyDataTest {
    @Test
    void adoptedIntervalKeepsOriginalSheetAndChosenDetourAfterDiskRoundTrip(@TempDir Path root)
            throws Exception {
        var docs = SurveyFixtures.papers(true);
        var interval = docs.getLast().id();
        var options = LkjSurveyImport.options(docs);
        var up = options.stream().filter(o -> o.direction() == LineDirection.UP).findFirst().orElseThrow();
        var detour = options.stream().filter(o -> o.length() == 440).findFirst().orElseThrow();
        var project = LkjSurveyImport.append(reviewed(Project.empty("区间"), docs), up.id(), detour.id(), "经绕行线");
        var disk = UUID.randomUUID();
        try (var volume = new PathWorkVolume(disk, root)) {
            new LkjProjectService(volume).save("work/project.nbt", project);
        }
        docs.clear();
        Project reopened;
        try (var volume = new PathWorkVolume(disk, root)) {
            reopened = new LkjProjectService(volume).open("work/project.nbt");
        }
        assertEquals(project, reopened);
        var survey = reopened.survey();
        assertEquals(3, survey.library().size());
        assertEquals(1, survey.snapshots().size());
        assertEquals(3, survey.snapshots().getFirst().drawings().size());
        var normal = reopened.journeys().getFirst();
        var reverse = reopened.reverseOf(normal.id()).orElseThrow();
        var downPath = survey.path(normal.downRouteId()).orElseThrow();
        assertEquals(detour.id(), downPath.optionId());
        var location = downPath.pointAt(100).orElseThrow();
        assertEquals(interval, location.sheetId());
        assertEquals("detour", location.point().edge());
        assertEquals(30, location.point().at());
        assertEquals(List.of(100d), downPath.positionsOf(location));
        assertEquals(List.of(340d), survey.path(reverse.upRouteId()).orElseThrow().positionsOf(location));
        assertTrue(survey.path(normal.upRouteId()).orElseThrow().positionsOf(location).isEmpty());
        for (var route : reopened.routes()) {
            var path = survey.path(route.id()).orElseThrow();
            for (double at : List.of(0d, 50d, 70d, 150d, route.length())) {
                assertEquals(List.of(at), path.positionsOf(path.pointAt(at).orElseThrow()));
            }
            assertTrue(path.pointAt(-1).isEmpty());
            assertTrue(path.pointAt(route.length() + 1).isEmpty());
        }
    }

    @Test
    void refreshingOnePairPreservesOtherPairsAndUnscannedSheets() throws Exception {
        var docs = LkjSurveyImportTest.papers();
        var extra = LkjSurveyImportTest.papers().getFirst();
        var all = new ArrayList<>(docs);
        all.add(extra);
        var first = append(Project.empty("多交路"), all);
        var both = append(first, docs);
        var a = both.journeys().getFirst();
        var b = both.journeys().get(2);
        assertEquals(3, both.survey().library().size());
        assertEquals(2, both.survey().snapshots().getFirst().drawings().size());
        var adoptedB = both.survey().path(b.downRouteId()).orElseThrow();
        docs.getFirst().name = "甲改";
        var target = docs.getLast();
        var rail = SurveyFixtures.rail("down", 100, 250, "d1", "d2", 100, 250);
        target.map = new SurveyRails(List.of(rail, target.map.rails.getLast()), target.map.gates, target.map.turns);
        var plan = target.routes.getFirst().adopted;
        plan.end = new SurveyDocument.Waypoint(rail.point(250));
        plan.path = List.of(new SurveyRails.Leg("down", 100, 250));
        var revised = reviewed(both, docs);
        assertEquals(both.survey().snapshots(), revised.survey().snapshots());
        assertEquals(both.routes(), revised.routes());
        var current = LkjSurveyImport.refresh(revised,
                both.survey().path(a.upRouteId()).orElseThrow().optionId(),
                both.survey().path(a.downRouteId()).orElseThrow().optionId(), a.id());
        var reopened = LkjDataCodec.decodeProject(LkjDataCodec.encodeProject(current));
        var survey = reopened.survey();
        assertEquals(2, survey.snapshots().size());
        assertEquals(3, survey.library().size());
        assertTrue(survey.library().stream().anyMatch(d -> d.id().equals(extra.id())));
        assertEquals("甲改", survey.library().getFirst().document().name());
        assertEquals(250, reopened.route(a.downRouteId()).orElseThrow().length());
        assertEquals(200, reopened.route(b.downRouteId()).orElseThrow().length());
        assertEquals(230, survey.path(a.downRouteId()).orElseThrow().pointAt(230).orElseThrow().point().at());
        assertTrue(survey.path(b.downRouteId()).orElseThrow().pointAt(230).isEmpty());
        assertEquals(adoptedB, survey.path(b.downRouteId()).orElseThrow());
        assertEquals("甲", adoptedB.sections().getFirst().drawing().document().name());
        var adoptedA = survey.path(a.downRouteId()).orElseThrow().sections().getFirst().drawing();
        adoptedA.document().name = "编辑副本";
        assertEquals("甲改", adoptedA.document().name());
        assertEquals("甲", first.survey().library().getFirst().document().name());
    }

    @Test
    void replacementAndAdditionCanBeSkippedWithoutLosingUnscannedSheets() {
        var docs = LkjSurveyImportTest.papers();
        var project = reviewed(Project.empty("清单"), docs);
        var renamed = docs.getFirst().copy();
        renamed.name = "甲改";
        var another = LkjSurveyImportTest.papers().getLast();
        assertEquals(docs.getLast().name(), another.name());
        var preview = new LkjSurveyUpdate(project.survey(), List.of(another, renamed));
        renamed.name = "预览后又改了";
        assertEquals(List.of(LkjSurveyUpdate.Change.UPDATED, LkjSurveyUpdate.Change.RETAINED,
                        LkjSurveyUpdate.Change.ADDED),
                preview.rows().stream().map(LkjSurveyUpdate.Row::change).toList());
        var skip = preview.apply(Collections.nCopies(3, LkjSurveyUpdate.Decision.KEEP));
        assertSame(project, project.withLibrary(skip));
        var accepted = project.withLibrary(preview.apply(
                preview.rows().stream().map(LkjSurveyUpdate.Row::proposed).toList()));
        assertEquals(List.of("甲改", "乙", "乙"), accepted.survey().documents().stream().map(SurveyDocument::name).toList());
        assertEquals(List.of(renamed.id(), docs.getLast().id(), another.id()),
                accepted.survey().library().stream().map(LkjSurveyData.Drawing::id).toList());
        assertEquals(docs, project.survey().documents());
    }

    @Test
    void repeatedSheetInOneScanMustAgreeBeforeAnyReplacement() {
        var docs = LkjSurveyImportTest.papers();
        var sheet = docs.getFirst();
        var copy = sheet.copy();
        var once = new LkjSurveyUpdate(LkjSurveyData.EMPTY, List.of(sheet, copy));
        assertEquals(1, once.rows().size());
        copy.name = "另一份修订";
        var project = reviewed(Project.empty("重复图"), docs);
        assertThrows(IllegalArgumentException.class,
                () -> new LkjSurveyUpdate(project.survey(), List.of(sheet, copy)));
        assertEquals(docs, project.survey().documents());
    }

    @Test
    void stockUsesActualLegsAndOwnLengthEvenAfterTheStation() throws Exception {
        var docs = LkjStockImportTest.papers(180);
        var p = append(Project.empty("股道"), docs);
        var survey = LkjDataCodec.decodeProject(LkjDataCodec.encodeProject(p)).survey();
        var down = p.route(p.journeys().getFirst().downRouteId()).orElseThrow();
        var stock = down.tracks().stream().filter(t -> !t.mainLine()
                && t.stationId().equals(docs.getFirst().stationId())).findFirst().orElseThrow();
        var main = survey.path(down.id()).orElseThrow();
        var side = survey.path(stock.pathRouteId()).orElseThrow();
        var exit = side.pointAt(190).orElseThrow();
        assertEquals("s0", exit.point().edge());
        assertEquals(170, exit.point().at());
        assertEquals(List.of(190d), side.positionsOf(exit));
        assertTrue(main.positionsOf(exit).isEmpty());
        var next = main.pointAt(161).orElseThrow();
        assertEquals(List.of(241d), side.positionsOf(next));
        assertEquals(next, side.pointAt(241).orElseThrow());
    }

    @Test
    void handEnteredSignalOnAnUpRouteLocatesOnItsOriginalDrawing() throws Exception {
        var docs = LkjSurveyImportTest.papers();
        var project = append(Project.empty("表格"), docs);
        var up = project.journeys().getFirst().upRouteId();
        var edited = LkjProjectEdits.edit(project, up, LkjProjectEdits.Kind.SIGNAL, -1,
                Map.of("number", "T9", "kind", "BLOCK", "direction", "FORWARD", "at", "170", "station", "", "automatic", "false", "huAdvance", "DEFAULT"));
        var reopened = LkjDataCodec.decodeProject(LkjDataCodec.encodeProject(edited));
        var signal = reopened.route(up).orElseThrow().signals().stream()
                .filter(s -> s.number().equals("T9")).findFirst().orElseThrow();
        var path = reopened.survey().path(up).orElseThrow();
        var location = path.pointAt(signal.at()).orElseThrow();
        assertEquals(docs.getFirst().id(), location.sheetId());
        assertEquals(docs.getFirst().map.pointAt("up", 130), location.point());
        assertEquals(List.of(170d), path.positionsOf(location));
    }

    @Test
    void repeatedVisitsKeepBothOffsetsAndCountTheTurnOnlyOnce() {
        var doc = LkjSurveyImportTest.papers().getFirst();
        var drawing = new LkjSurveyData.Drawing(doc);
        var sections = List.of(
                new LkjSurveyData.Section(drawing, UUID.randomUUID(), List.of(new SurveyRails.Leg("down", 0, 100))),
                new LkjSurveyData.Section(drawing, UUID.randomUUID(), List.of(new SurveyRails.Leg("down", 100, 0))));
        var path = new LkjSurveyData.Path(UUID.randomUUID(), UUID.randomUUID(), sections);
        var point = path.pointAt(35).orElseThrow();
        assertEquals(List.of(35d, 165d), path.positionsOf(point));
        assertEquals(List.of(100d), path.positionsOf(path.pointAt(100).orElseThrow()));
        assertTrue(path.positionsOf(new LkjSurveyData.Location(UUID.randomUUID(), point.point())).isEmpty());
    }

    @Test
    void manualRoutesHaveNoMapAndDeletingMeasuredPathsLeavesLibraryIntact() {
        var p = append(Project.empty("删径路"), LkjSurveyImportTest.papers());
        var manual = LkjProjectEdits.edit(p, null, LkjProjectEdits.Kind.ROUTE, -1,
                Map.of("number", "10", "name", "手编", "length", "300", "direction", "FORWARD"));
        assertTrue(manual.survey().path(manual.routes().getLast().id()).isEmpty());
        var normal = manual.journeys().getFirst();
        var reverse = manual.reverseOf(normal.id()).orElseThrow();
        var once = remove(manual, normal.downRouteId());
        assertTrue(once.survey().path(normal.downRouteId()).isEmpty());
        assertTrue(once.survey().path(reverse.upRouteId()).isEmpty());
        assertTrue(once.survey().path(normal.upRouteId()).isPresent());
        var twice = remove(once, normal.upRouteId());
        assertTrue(twice.survey().snapshots().isEmpty());
        assertEquals(p.survey().library(), twice.survey().library());
    }

    private static Project remove(Project project, UUID routeId) {
        return LkjProjectEdits.delete(project, routeId, LkjProjectEdits.Kind.ROUTE,
                project.routes().indexOf(project.route(routeId).orElseThrow()));
    }

    @Test
    void missingAdoptedDrawingCannotFallBackToLatestAndPreviousVersionsAreRejected() {
        var p = append(Project.empty("损坏测试"), LkjSurveyImportTest.papers());
        var file = LkjDataCodec.writeProject(p);
        assertEquals(4, file.getInt("SchemaVersion"));
        var snapshot = file.getList("surveySnapshots", Tag.TAG_COMPOUND).getCompound(0);
        snapshot.getList("drawings", Tag.TAG_COMPOUND).clear();
        assertThrows(IllegalArgumentException.class, () -> LkjDataCodec.readProject(file));
        var old = LkjDataCodec.writeProject(p);
        for (int previous : List.of(1, 2, 3)) {
            old.putInt("SchemaVersion", previous);
            assertThrows(IllegalArgumentException.class, () -> LkjDataCodec.readProject(old));
        }
    }

    @Test
    void publishedFilesContainNoProjectDrawings() throws Exception {
        var p = LkjReverseJourneyTest.fixture();
        assertFalse(p.survey().snapshots().isEmpty());
        var files = LkjDataCodec.compile(p);
        assertTrue(LkjDataCodec.load(files).valid());
        for (var file : files.list()) {
            var tag = LkjDataCodec.decompress(file.bytes());
            assertEquals(tag.getString("file").equals(LkjDataCodec.GPS_FILE) ? 1 : 2, tag.getInt("SchemaVersion"));
            assertFalse(tag.contains("surveyLibrary"));
            assertFalse(tag.contains("surveySnapshots"));
        }
    }
}
