package cn.kycraft.kuayue.interlocking.survey;

import static cn.kycraft.kuayue.interlocking.survey.SurveyDocument.*;
import static cn.kycraft.kuayue.interlocking.survey.SurveyRails.*;

import static org.junit.jupiter.api.Assertions.*;

import net.minecraft.world.phys.Vec3;

import org.junit.jupiter.api.Test;

import java.util.*;

class SurveyDocumentCodecTest {
    private static SurveyDocument complete() {
        var d = new SurveyDocument();
        d.id = UUID.randomUUID();
        d.station = UUID.randomUUID();
        d.name = "测试站";
        d.stationCode = "CS";
        d.dimension = "minecraft:overworld";
        var rail =
                new Rail("edge", "a", "b", 0, 100, List.of(Vec3.ZERO, new Vec3(100, 0, 0)), null);
        d.map =
                new SurveyRails(
                        List.of(rail),
                        List.of(new Gate(rail.point(0), true, SignalKind.ENTRY)),
                        List.of(),
                        Set.of("a"),
                        Map.of(),
                        List.of(),
                        List.of(new AxlePoint(rail.point(10), true, UUID.randomUUID())));
        d.seed = rail.point(20);
        var line = UUID.randomUUID();
        var approval = UUID.randomUUID();
        d.lines.add(new Line(line, "测试线上行", approval, "测试线批复"));
        var stock = new Stock();
        stock.name = "I股";
        stock.point = rail.point(50);
        stock.tangent = new Vec3(1, 0, 0);
        stock.pending = true;
        stock.pins = List.of(rail.point(20), rail.point(70));
        stock.path = List.of(new Leg("edge", 20, 70));
        stock.alongTangent = true;
        d.stocks.add(stock);
        var route = new Route(new RouteService(line, RouteService.Direction.UP, 2));
        d.routes.add(route);
        route.adopted = new RoutePlan();
        route.adopted.start = new Waypoint(rail.point(0));
        route.adopted.end = new Waypoint(rail.point(100));
        var via = new Waypoint(rail.point(50));
        via.stock = stock.id;
        via.reverse = true;
        route.adopted.via.add(via);
        route.adopted.path = List.of(new Leg("edge", 0, 100));
        route.adopted.pending = true;
        route.draft = new RouteDraft();
        route.adopted.copyTo(route.draft);
        route.draft.end.point = rail.point(90);
        route.draft.preview = List.of(new Leg("edge", 0, 90));
        route.section = new RouteSection(rail.point(0), rail.point(100), true);
        var mark = new MileageMark();
        mark.point = rail.point(40);
        mark.millimetres = -1234567;
        mark.pending = true;
        route.mileage.add(mark);
        var centre = new Located(rail.point(60));
        centre.name = "站中心";
        route.centres.add(centre);
        var source = new MileageSource();
        source.point = rail.point(30);
        source.visit = route.id;
        d.base = source;
        var ref = new MileageReference();
        ref.point = rail.point(70);
        ref.source = source.copy();
        route.references.add(ref);
        var declaration = new Declaration();
        declaration.station = UUID.randomUUID();
        declaration.remotePass = 3;
        declaration.local = new Located(rail.point(100));
        declaration.remote = new Located(new Point("other", 0, new Vec3(200, 0, 0)));
        route.declarations.add(declaration);
        d.selection.line = line;
        d.selection.route = route.id;
        d.selection.filter = line;
        d.selection.direction = RouteService.Direction.UP;
        d.selection.pass = 2;
        d.selection.page = 7;
        d.selection.pageCount = 9;
        d.selection.mode = StationSheet.Mode.ROUTE;
        return d;
    }

    @Test
    void completeDocumentAndDraftSurviveStorageRoundTrip() {
        var original = complete();
        var encoded = SurveyDocumentCodec.encode(original);
        assertEquals(SurveyDocumentCodec.VERSION, encoded.getInt("SchemaVersion"));
        var restored = SurveyDocumentCodec.decode(encoded);
        assertEquals(original, restored);
        assertEquals(original.map.axleCounters, restored.map.axleCounters);
        assertEquals(original.lines.getFirst().approvalId(), restored.lines.getFirst().approvalId());
        assertEquals(
                original.lines.getFirst().approvalName(),
                restored.lines.getFirst().approvalName());
        assertEquals(original.hashCode(), restored.hashCode());
        restored.routes.getFirst().draft.via.clear();
        restored.routes.getFirst().references.getFirst().source.visit = null;
        restored.stocks.getFirst().name = "changed";
        assertEquals(original, SurveyDocumentCodec.decode(encoded));
    }

    @Test
    void snapshotsOwnAllEditableState() {
        var original = complete();
        var copied = original.copy();
        assertEquals(original, copied);
        copied.selection.page = 0;
        copied.routes.getFirst().draft.start.name = "changed";
        copied.routes.getFirst().adopted.via.clear();
        copied.routes.getFirst().declarations.getFirst().remote.point = null;
        copied.base.visit = null;
        var expected = SurveyDocumentCodec.decode(SurveyDocumentCodec.encode(original));
        assertEquals(expected, original);
        assertNotEquals(original, copied);
        assertEquals(1, original.routes.getFirst().adopted.via.size());
        assertEquals("", original.routes.getFirst().draft.start.name);
        assertNotNull(original.base.visit);
        assertNotNull(original.routes.getFirst().declarations.getFirst().remote.point);
    }

    @Test
    void automaticSectionAndUnfinishedDraftRemainDistinct() {
        var original = complete();
        var route = original.routes.getFirst();
        RouteEdits.automatic(route);
        route.draft = new RouteDraft();
        route.draft.start = new Waypoint(original.seed);
        var restored = SurveyDocumentCodec.decode(SurveyDocumentCodec.encode(original));
        assertEquals(original, restored);
        assertNull(restored.routes.getFirst().adopted);
        assertTrue(restored.routes.getFirst().draft.preview.isEmpty());
        assertEquals(
                new SurveyDocument(),
                SurveyDocumentCodec.decode(SurveyDocumentCodec.encode(new SurveyDocument())));
    }

    @Test
    void geometryDoesNotRetainCallerOwnedCollections() {
        var shape = new ArrayList<>(List.of(Vec3.ZERO, new Vec3(100, 0, 0)));
        var rails = new ArrayList<Rail>();
        rails.add(new Rail("edge", "a", "b", 0, 100, shape, null));
        var turns = new HashSet<>(Set.of("a"));
        var map = new SurveyRails(rails, List.of(), turns);
        shape.clear();
        rails.clear();
        turns.clear();
        assertEquals(1, map.rails.size());
        assertEquals(2, map.rails.getFirst().shape().size());
        assertEquals(Set.of("a"), map.turns);
    }

    @Test
    void capturedRailReferencesDoNotShareMutableCreateNodes() {
        var a =
                new com.simibubi.create.content.trains.graph.TrackNodeLocation(0, 64, 0)
                        .in(net.minecraft.world.level.Level.OVERWORLD);
        var b =
                new com.simibubi.create.content.trains.graph.TrackNodeLocation(100, 64, 0)
                        .in(net.minecraft.world.level.Level.OVERWORLD);
        a.yOffsetPixels = 3;
        var ref = new RailRef(a, b, 30, true);
        var expected = ref.address();
        a.dimension = net.minecraft.world.level.Level.NETHER;
        a.yOffsetPixels = 9;
        ref.from().dimension = net.minecraft.world.level.Level.END;
        ref.to().yOffsetPixels = 12;
        assertEquals(expected, ref.address());
        assertEquals(3, ref.from().yOffsetPixels);
        assertEquals(ref, SurveyDocumentCodec.reference(SurveyDocumentCodec.reference(ref)));
        var point = new Point("edge", 30, new Vec3(30, 64, 0));
        for (var field :
                List.of(
                        new FieldTarget(ref, point, null, null, StationSheet.Mode.ROUTE),
                        new FieldTarget(
                                ref,
                                point,
                                new net.minecraft.core.BlockPos(30, 65, 2),
                                "kuayue:entry",
                                StationSheet.Mode.SURVEY)))
            assertEquals(field, SurveyDocumentCodec.field(SurveyDocumentCodec.field(field)));
    }

    @Test
    void stockPreviewKeepsItsOptionalCorrectionContextAcrossTransport() {
        var d = complete();
        var stock = d.stocks.getFirst();
        for (var preview :
                List.of(
                        new StockPreview(d.dimension, d.map, stock.path, true, null, null),
                        new StockPreview(
                                d.dimension, d.map, stock.path, false, stock.path, d.seed)))
            assertEquals(
                    preview, SurveyDocumentCodec.preview(SurveyDocumentCodec.preview(preview)));
    }

    @Test
    void mergingCopiesThatShareImmutableGeometryRetainsRoutesAndMileage() {
        var document = complete();
        document.stocks.clear();
        var route = document.routes.getFirst();
        route.adopted.via.clear();
        route.adopted.pending = false;
        route.draft = null;
        route.section = null;
        var rail = document.map.rails.getFirst();
        document.map =
                new SurveyRails(
                        List.of(rail),
                        List.of(
                                new Gate(rail.point(0), true, SignalKind.ENTRY),
                                new Gate(rail.point(100), false, SignalKind.ENTRY)),
                        Set.of());
        route.mileage.getFirst().pending = false;
        var base = new StationSheet(document);
        var incoming = new StationSheet(base.snapshot());
        assertSame(base.map(), incoming.map());
        incoming.document.stationCode = "OTHER";
        incoming.document.name = "来图";
        var merged = SheetMerge.merge(base, incoming, true);
        assertEquals(document.name, merged.name());
        assertEquals(base.map(), merged.map());
        assertEquals(route.adopted.path, merged.document.routes.getFirst().path());
        assertFalse(merged.document.routes.getFirst().mileage.getFirst().pending);
        assertEquals(
                -1234567,
                PaperMileage.calibration(merged.document.routes.getFirst(), route.path())
                        .getFirst()
                        .mm());
        assertEquals(document, base.snapshot());
    }

    @Test
    void legacyVersionFieldExplainsThatTheSheetMustBeRecreated() {
        var legacy = SurveyDocumentCodec.encode(complete());
        legacy.remove("SchemaVersion");
        legacy.putInt("Version", 5);
        var ex = assertThrows(IllegalArgumentException.class, () -> SurveyDocumentCodec.decode(legacy));
        assertTrue(ex.getMessage().contains("重新测绘"));
    }
}
