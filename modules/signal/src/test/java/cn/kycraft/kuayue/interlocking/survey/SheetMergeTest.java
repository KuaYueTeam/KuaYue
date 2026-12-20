package cn.kycraft.kuayue.interlocking.survey;

import static org.junit.jupiter.api.Assertions.*;

import com.simibubi.create.content.trains.graph.TrackNodeLocation;

import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;

import org.junit.jupiter.api.Test;

import java.util.*;

class SheetMergeTest {
    private static SurveyRails.Rail rail(String edge, double x1, double x2, double z) {
        return rail(edge, new Vec3(x1, 64, z), new Vec3(x2, 64, z));
    }

    private static SurveyRails.Rail rail(String edge, Vec3 a, Vec3 b) {
        var ref =
                new RailRef(
                        new TrackNodeLocation(a).in(Level.OVERWORLD),
                        new TrackNodeLocation(b).in(Level.OVERWORLD),
                        0,
                        true);
        return new SurveyRails.Rail(
                edge, a.toString(), b.toString(), 0, a.distanceTo(b), List.of(a, b), ref);
    }

    private static StationSheet sheet(SurveyRails.Rail... rails) {
        var document = new SurveyDocument();
        document.id = UUID.randomUUID();
        document.dimension = "minecraft:overworld";
        document.map = new SurveyRails(List.of(rails), List.of(), Set.of());
        return new StationSheet(document);
    }

    @Test
    void equivalentSubdivisionUsesIncomingEdgesOnce() {
        var old = sheet(rail("old", 0, 20, 0));
        var incoming = sheet(rail("left", 0, 8, 0), rail("right", 8, 20, 0));
        var merged = SheetMerge.merge(old, incoming, true).map();
        assertEquals(
                Set.of("left", "right"),
                merged.rails.stream()
                        .map(SurveyRails.Rail::edge)
                        .collect(java.util.stream.Collectors.toSet()));
        assertEquals(20, merged.rails.stream().mapToDouble(r -> r.hi() - r.lo()).sum());
    }

    @Test
    void parallelTracksAreNotDuplicates() {
        var merged =
                SheetMerge.merge(sheet(rail("one", 0, 20, 0)), sheet(rail("two", 0, 20, 1)), true);
        assertEquals(2, merged.map().rails.size());
        assertEquals(40, merged.map().rails.stream().mapToDouble(r -> r.hi() - r.lo()).sum());
    }

    @Test
    void aGapIsNotCoverageAndFailureDoesNotChangeEitherDrawing() {
        var old = sheet(rail("old", 0, 20, 0));
        var incoming = sheet(rail("left", 0, 8, 0), rail("right", 12, 20, 0));
        var before = old.snapshot();
        var other = incoming.snapshot();
        assertThrows(IllegalArgumentException.class, () -> SheetMerge.merge(old, incoming, true));
        assertEquals(before, old.snapshot());
        assertEquals(other, incoming.snapshot());
    }

    @Test
    void partialOverlapDoesNotPretendToBeEquivalentSubdivision() {
        assertThrows(
                IllegalArgumentException.class,
                () ->
                        SheetMerge.merge(
                                sheet(rail("old", 0, 20, 0)), sheet(rail("new", 5, 25, 0)), true));
    }

    @Test
    void aRetainedBranchCannotLoseItsJunction() {
        var branching =
                sheet(
                        rail("left", 0, 10, 0),
                        rail("right", 10, 20, 0),
                        rail("branch", new Vec3(10, 64, 0), new Vec3(10, 64, 10)));
        var straight = sheet(rail("through", 0, 20, 0));
        // A shared coordinate alone is not a turnout: use the saved allowed connections.
        assertEquals(2, SheetMerge.merge(branching, straight, true).map().rails.size());
        var map = branching.map();
        branching.document.map =
                new SurveyRails(map.rails, map.gates, Set.of("left+>branch+", "branch->left-"));
        var failure =
                assertThrows(
                        IllegalArgumentException.class,
                        () -> SheetMerge.merge(branching, straight, true));
        assertTrue(failure.getMessage().contains("连接关系不同"));
        assertEquals(3, SheetMerge.merge(straight, branching, true).map().rails.size());
    }

    @Test
    void drawingsFromDifferentDimensionsCannotBeCombined() {
        var a = sheet(rail("one", 0, 20, 0));
        var b = sheet(rail("two", 0, 20, 0));
        b.document.dimension = "minecraft:the_nether";
        assertThrows(IllegalArgumentException.class, () -> SheetMerge.merge(a, b, true));
    }

    @Test
    void microSubdivisionsWithinEpsAreCollapsedCleanly() {
        // Two sheets splitting the SAME edge at cut offsets differing by <= SurveyRails.EPS.
        var a =
                sheet(
                        new SurveyRails.Rail(
                                "shared", "n0", "n1", 0, 10, List.of(new Vec3(0, 64, 0), new Vec3(10, 64, 0))),
                        new SurveyRails.Rail(
                                "shared",
                                "n0",
                                "n1",
                                10,
                                20,
                                List.of(new Vec3(10, 64, 0), new Vec3(20, 64, 0))));
        var b =
                sheet(
                        new SurveyRails.Rail(
                                "shared",
                                "n0",
                                "n1",
                                0,
                                10 + 1e-6,
                                List.of(new Vec3(0, 64, 0), new Vec3(10 + 1e-6, 64, 0))),
                        new SurveyRails.Rail(
                                "shared",
                                "n0",
                                "n1",
                                10 + 1e-6,
                                20,
                                List.of(new Vec3(10 + 1e-6, 64, 0), new Vec3(20, 64, 0))));
        var merged = SheetMerge.merge(a, b, true).map();
        assertEquals(20.0, merged.rails.stream().mapToDouble(r -> r.hi() - r.lo()).sum(), 1e-5);
        assertTrue(merged.rails.stream().allMatch(r -> r.hi() - r.lo() > SurveyRails.EPS));
    }
}
