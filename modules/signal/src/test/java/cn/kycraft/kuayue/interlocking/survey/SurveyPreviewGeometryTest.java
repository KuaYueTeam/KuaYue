package cn.kycraft.kuayue.interlocking.survey;

import static org.junit.jupiter.api.Assertions.*;

import net.minecraft.world.phys.Vec3;
import org.junit.jupiter.api.Test;
import java.util.*;

class SurveyPreviewGeometryTest {
    private static void vector(Vec3 expected, Vec3 actual) {
        assertEquals(expected.x, actual.x, 1e-7);
        assertEquals(expected.y, actual.y, 1e-7);
        assertEquals(expected.z, actual.z, 1e-7);
    }
    private static void orthogonal(SurveyPreviewGeometry.Frame frame) {
        assertEquals(1, frame.right().length(), 1e-7);
        assertEquals(1, frame.up().length(), 1e-7);
        assertEquals(1, frame.normal().length(), 1e-7);
        assertEquals(0, frame.right().dot(frame.up()), 1e-7);
        vector(frame.normal(), frame.right().cross(frame.up()));
    }

    @Test
    void oppositeObserversReverseTheWholeBaselineWithoutMirroringGlyphs() {
        var tangent = new Vec3(1, .15, 0).normalize();
        for (var eye : List.of(new Vec3(0, 2, 8), new Vec3(0, 2, -8))) {
            int sign = SurveyPreviewGeometry.readingDirection(tangent, eye, 1);
            var frame = SurveyPreviewGeometry.textFrame(tangent, eye, sign);
            orthogonal(frame);
            assertTrue(frame.normal().dot(eye) > 0);
            assertTrue(frame.up().y > 0);
            assertEquals(sign, frame.right().dot(tangent), 1e-7);
        }
        assertEquals(1, SurveyPreviewGeometry.readingDirection(tangent, new Vec3(0, 2, 8), -1));
        assertEquals(-1, SurveyPreviewGeometry.readingDirection(tangent, new Vec3(0, 2, -8), 1));
    }

    @Test
    void nearTangentViewsRetainReadingOrderAndProduceFiniteFrames() {
        var tangent = new Vec3(1, 0, 0);
        for (int sign : new int[] {-1, 1}) {
            for (double side : new double[] {-.1, -1e-8, 0, 1e-8, .1}) {
                var eye = new Vec3(10, .2, side);
                assertEquals(sign, SurveyPreviewGeometry.readingDirection(tangent, eye, sign));
                var frame = SurveyPreviewGeometry.textFrame(tangent, eye, sign);
                orthogonal(frame);
                assertTrue(frame.up().y >= 0);
                assertTrue(frame.normal().dot(eye) > 0);
                vector(frame.right(), SurveyPreviewGeometry.glyphFrame(Vec3.ZERO, frame, sign).right());
            }
        }
        orthogonal(SurveyPreviewGeometry.textFrame(Vec3.ZERO, Vec3.ZERO, 1));
    }

    @Test
    void aCurvedWordRetainsOneDirectionForEveryGlyph() {
        var eye = new Vec3(0, 3, -8);
        int sign = SurveyPreviewGeometry.readingDirection(new Vec3(1, 0, 0), eye, 1);
        var word = SurveyPreviewGeometry.textFrame(new Vec3(1, 0, 0), eye, sign);
        for (double angle : new double[] {-.3, -.15, 0, .15, .3}) {
            var tangent = new Vec3(Math.cos(angle), .05, Math.sin(angle)).normalize();
            var glyph = SurveyPreviewGeometry.glyphFrame(tangent, word, sign);
            orthogonal(glyph);
            assertEquals(-1, glyph.right().dot(tangent), 1e-7);
            assertTrue(glyph.up().y > 0);
            assertTrue(glyph.normal().dot(eye) > 0);
        }
    }

    @Test
    void flagsKeepThePhysicalControlDirectionAndTheirRootAtTheTep() {
        var anchor = new Vec3(5, 64, 9);
        for (var tangent : List.of(new Vec3(1, 0, 0), new Vec3(-1, 0, 0), new Vec3(1, .2, 1).normalize())) {
            var lines = SurveyPreviewGeometry.marker(StockPreview.MarkerKind.SIGNAL, anchor, tangent);
            vector(anchor, lines.getFirst().a());
            var tip = lines.get(1).b();
            assertEquals(.60, tip.subtract(anchor).dot(tangent), 1e-7);
            assertEquals(0, lines.getFirst().b().subtract(anchor).dot(tangent), 1e-7);
            var upper = SurveyPreviewGeometry.marker(StockPreview.MarkerKind.SIGNAL, anchor, tangent, 1);
            vector(anchor, upper.getFirst().a());
            assertEquals(.60, upper.get(1).b().subtract(anchor).dot(tangent), 1e-7);
            assertEquals(1.05, upper.get(1).b().distanceTo(tip), 1e-7);
        }
    }

    @Test
    void stationUsesTwoClosedRingsAndMileageUsesTeethAndTwoSlashes() {
        var anchor = new Vec3(0, 64, 0);
        var station = SurveyPreviewGeometry.marker(StockPreview.MarkerKind.STATION, anchor, new Vec3(1, 0, 0));
        vector(anchor, station.getFirst().a());
        assertEquals(65, station.size());
        vector(station.get(1).a(), station.get(32).b());
        vector(station.get(33).a(), station.get(64).b());
        var mileage = SurveyPreviewGeometry.marker(StockPreview.MarkerKind.MILEAGE, anchor, new Vec3(1, 0, 0));
        vector(anchor, mileage.getFirst().a());
        assertEquals(15, mileage.size());
        assertTrue(mileage.get(13).b().y > mileage.get(13).a().y);
        assertTrue(mileage.get(14).b().x > mileage.get(14).a().x);
    }

    @Test
    void overlappingMainAndStockPathsKeepDifferentLanesWithoutMovingMarkers() {
        var red = SurveyPreviewGeometry.lineOffset(new Vec3(1, 0, 0), StockPreview.Role.MAINLINE, true);
        var blue = SurveyPreviewGeometry.lineOffset(new Vec3(1, 0, 0), StockPreview.Role.STOCK, true);
        assertEquals(red.y, blue.y);
        assertEquals(.22, red.distanceTo(blue), 1e-7);
        vector(new Vec3(0, .2, 0), SurveyPreviewGeometry.lineOffset(new Vec3(1, 0, 0), StockPreview.Role.STOCK, false));
    }

    @Test
    void curveSamplingUsesSavedShapeAndPreservesReverseTraversal() {
        var map = new SurveyRails(List.of(new SurveyRails.Rail("curve", "a", "b", 0, 20,
                List.of(new Vec3(0, 64, 0), new Vec3(8, 65, 2), new Vec3(14, 66, 8)))), List.of(), Set.of());
        var forward = new SurveyPreviewGeometry.Path(map, List.of(new SurveyRails.Leg("curve", 0, 20)));
        var reverse = new SurveyPreviewGeometry.Path(map, List.of(new SurveyRails.Leg("curve", 20, 0)));
        vector(forward.at(3).position(), reverse.at(17).position());
        assertTrue(forward.at(3).tangent().dot(reverse.at(17).tangent()) < -.99);
        assertTrue(forward.at(3).tangent().dot(forward.at(17).tangent()) < .99);
    }

    @Test
    void pathNamesRepeatByDistanceAndKeepBothRolesSeparateEvenOnShortTracks() {
        for (double length : new double[] {1, 3, 8, 45, 100}) {
            for (double wordWidth : new double[] {1.1, 12}) {
                var red = SurveyPreviewGeometry.labelCentres(length, wordWidth, StockPreview.Role.MAINLINE);
                var blue = SurveyPreviewGeometry.labelCentres(length, wordWidth, StockPreview.Role.STOCK);
                double width = Math.min(wordWidth, length * .4);
                for (var positions : List.of(red, blue)) for (int i = 0; i < positions.size(); i++) {
                    assertTrue(positions.get(i) - width / 2 >= 0);
                    assertTrue(positions.get(i) + width / 2 <= length);
                    if (i > 0) assertTrue(positions.get(i) - positions.get(i - 1) > width);
                }
                for (double a : red) for (double b : blue) assertTrue(Math.abs(a - b) > width);
            }
        }
        assertTrue(SurveyPreviewGeometry.labelCentres(45, 1.1, StockPreview.Role.MAINLINE).size() >= 4);
        assertTrue(SurveyPreviewGeometry.labelCentres(45, 1.1, StockPreview.Role.STOCK).size() >= 4);
    }

    @Test
    void previewRoundTripCarriesStableSignalIdentityNumberAndDraftGeometry() {
        var document = new SurveyDocument();
        document.dimension = "minecraft:overworld";
        var signal = new SurveyRails.Gate(new SurveyRails.Point("a", 2, new Vec3(2, 64, 0)), false,
                SurveyRails.SignalKind.EXIT, UUID.randomUUID(), "SF3");
        document.map = new SurveyRails(List.of(new SurveyRails.Rail("a", "0", "1", 0, 10,
                List.of(new Vec3(0, 64, 0), new Vec3(10, 64, 0)))), List.of(signal), Set.of());
        UUID stock = UUID.randomUUID();
        var preview = StockPreview.of(document, null, stock, List.of(new SurveyRails.Leg("a", 1, 8)), null, null);
        var copy = SurveyDocumentCodec.preview(SurveyDocumentCodec.preview(preview));
        // NBT canonicalises signed zero; compare the persisted snapshot and numeric direction.
        assertEquals(SurveyDocumentCodec.preview(preview), SurveyDocumentCodec.preview(copy));
        assertEquals("出站-SF3", copy.markers().getFirst().label());
        assertEquals(signal.id(), copy.markers().getFirst().id());
        vector(new Vec3(-1, 0, 0), copy.markers().getFirst().tangent());
        assertEquals(stock, copy.paths().getFirst().id());
    }
}
