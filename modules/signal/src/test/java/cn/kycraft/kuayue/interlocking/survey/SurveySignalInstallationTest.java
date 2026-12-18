package cn.kycraft.kuayue.interlocking.survey;

import static cn.kycraft.kuayue.interlocking.survey.SurveyRails.*;

import static org.junit.jupiter.api.Assertions.*;

import cn.kycraft.kuayue.interlocking.signal.*;

import net.minecraft.world.phys.Vec3;

import org.junit.jupiter.api.Test;

import java.util.*;

class SurveySignalInstallationTest {
    private SurveyDocument document() {
        var r = new Rail("r", "a", "b", 0, 100, List.of(Vec3.ZERO, new Vec3(100, 0, 0)));
        var config =
                new SignalConfiguration(
                        List.of(
                                SignalConfiguration.Column.parse("L H1 U"),
                                SignalConfiguration.Column.parse("H2 B A")),
                        false,
                        true,
                        12,
                        30);
        var d = new SurveyDocument();
        d.dimension = "minecraft:overworld";
        d.map =
                new SurveyRails(
                        List.of(r),
                        List.of(
                                new Gate(
                                        r.point(40),
                                        true,
                                        SignalKind.EXIT,
                                        UUID.randomUUID(),
                                        "SF3",
                                        config),
                                new Gate(
                                        r.point(40),
                                        false,
                                        SignalKind.EXIT,
                                        UUID.randomUUID(),
                                        "XF3",
                                        config)),
                        List.of(
                                new Insulator(r.point(40), UUID.randomUUID()),
                                new Insulator(r.point(70), UUID.randomUUID())),
                        Set.of());
        return d;
    }

    @Test
    void independentJointsAndActualLayoutSurviveCodecRenumberMergeAndClipping() {
        var d = document();
        var restored = SurveyDocumentCodec.decode(SurveyDocumentCodec.encode(d));
        assertEquals(d, restored);
        var numbered = SurveySignalNumbers.initialise(null, restored.map);
        var renamed = SurveySignalNumbers.rename(numbered, numbered.gates.getFirst().id(), "S9");
        assertEquals(d.map.insulators, renamed.insulators);
        assertEquals(
                d.map.gates.getFirst().configuration(), renamed.gates.getFirst().configuration());
        var clipped = renamed.restrictedTo(List.of(new Leg("r", 0, 50)));
        assertEquals(List.of(d.map.insulators.getFirst()), clipped.insulators);
        // Geometry merge must not replace IDs, numbers or a custom installation with defaults.
        var incoming = document();
        incoming.map = new SurveyRails(d.map.rails, List.of(), List.of(), Set.of());
        var merged = SheetMerge.merge(new StationSheet(d), new StationSheet(incoming), true);
        assertEquals(new HashSet<>(d.map.gates), new HashSet<>(merged.map().gates));
        assertEquals(d.map.insulators, merged.map().insulators);
        assertEquals(
                d.map.path(List.of(d.map.pointAt("r", 0), d.map.pointAt("r", 100))),
                new SurveyRails(d.map.rails, d.map.gates, Set.of())
                        .path(List.of(d.map.pointAt("r", 0), d.map.pointAt("r", 100))));
    }

    @Test
    void mapUsesInstalledLensesDeduplicatesSharedSheetsAndKeepsBothDirections() {
        var d = document();
        var diagram = PaperDiagram.of(List.of(new StationSheet(d), new StationSheet(d)), null);
        assertEquals(4, diagram.markers.size());
        assertEquals(
                2,
                diagram.markers.values().stream()
                        .filter(m -> m.kind() == PaperSymbols.Kind.SIGNAL)
                        .count());
        var signal =
                diagram.markers.values().stream()
                        .filter(m -> m.label().equals("出站-SF3"))
                        .findFirst()
                        .orElseThrow();
        var view = new PaperDiagram.View(0, 0, 2, 5, 0, 0);
        var glyph = signal.project(view, 0, 0, 1);
        assertEquals(
                8, glyph.circles().size()); // 6 lenses + inner blue dot + inner moon-white ring
        assertEquals(3, glyph.circles().stream().filter(PaperSymbols.Circle::filled).count());
        assertTrue(glyph.lines().size() > 2); // yellow hatching and two bases
        assertTrue(
                glyph.circles().stream().allMatch(c -> c.centre().x() > 80 && c.centre().y() < 0));
        var reverse =
                diagram.markers.values().stream()
                        .filter(m -> m.label().equals("出站-XF3"))
                        .findFirst()
                        .orElseThrow()
                        .project(view, 0, 0, 1);
        assertTrue(
                reverse.circles().stream()
                        .allMatch(c -> c.centre().x() < 80 && c.centre().y() > 0));
        var joint =
                diagram.markers.values().stream()
                        .filter(m -> m.kind() == PaperSymbols.Kind.ELECTRICAL_JOINT)
                        .findFirst()
                        .orElseThrow()
                        .project(view, 0, 0, 1);
        assertEquals(2, joint.circles().size());
        assertTrue(joint.lines().isEmpty());
        assertTrue(joint.circles().stream().allMatch(PaperSymbols.Circle::filled));
        assertTrue(diagram.svg("实测").contains("H2 B A"));
    }

    @Test
    void aSignalAloneDoesNotInventAnElectricalJoint() {
        var d = document();
        d.map = new SurveyRails(d.map.rails, d.map.gates, Set.of());
        var diagram = PaperDiagram.of(List.of(new StationSheet(d)), null);
        assertTrue(
                diagram.markers.values().stream()
                        .noneMatch(m -> m.kind() == PaperSymbols.Kind.ELECTRICAL_JOINT));
        assertEquals(1, diagram.strokes.size());
    }

    @Test
    void highEntryAndLowExitFollowPlanOrderWithTheirBasesOnTheSurveySection() {
        var view = new PaperDiagram.View(0, 0, 1, 1, 0, 0);
        var high =
                new PaperSymbols.Marker(
                                Vec3.ZERO,
                                new Vec3(1, 0, 0),
                                PaperSymbols.Kind.SIGNAL,
                                "X",
                                SignalConfiguration.Preset.ENTRY.configuration())
                        .project(view, 0, 0, 1);
        var centers =
                high.circles().stream()
                        .filter(c -> c.radius() == 4)
                        .map(c -> c.centre().x())
                        .toList();
        // From the foot of the mast: B, gap, U2, H, L, U1.
        assertEquals(List.of(13d, 25d, 33d, 41d, 49d), centers);
        assertEquals(
                33d,
                high.circles().stream()
                        .filter(PaperSymbols.Circle::filled)
                        .findFirst()
                        .orElseThrow()
                        .centre()
                        .x());
        var low =
                new PaperSymbols.Marker(
                                Vec3.ZERO,
                                new Vec3(1, 0, 0),
                                PaperSymbols.Kind.SIGNAL,
                                "S3",
                                SignalConfiguration.Preset.EXIT_SHUNT.templates.get(1).layout())
                        .project(view, 0, 0, 1);
        assertEquals(5, low.circles().stream().filter(c -> c.radius() == 4).count());
        assertEquals(
                new PaperSymbols.Point(4, -14),
                low.circles().stream()
                        .filter(PaperSymbols.Circle::filled)
                        .findFirst()
                        .orElseThrow()
                        .centre());
        assertEquals(3, low.circles().stream().filter(c -> c.centre().y() == -22).count());
        assertEquals(2, low.lines().stream().filter(l -> l.a().x() == 0 && l.b().x() == 0).count());
    }
}
