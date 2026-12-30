package cn.kycraft.kuayue.interlocking.design;

import static cn.kycraft.kuayue.interlocking.design.Station64DTest.signalByNumber;
import static org.junit.jupiter.api.Assertions.*;

import cn.kycraft.kuayue.interlocking.cbi.CbiInterlockingTable;
import cn.kycraft.kuayue.interlocking.survey.*;

import org.junit.jupiter.api.Test;

import java.util.*;

class SharedQingheTest {
    private static InterlockingProject configured(SurveyDocument doc) {
        return Phase1MultiAreaTest.configured(List.of(doc), List.of(doc.id()));
    }

    @Test
    void addingAndMovingSecondCardPreservesWiringAndActualReceivingCodes() throws Exception {
        var fixture = new SharedQinghe();
        var packs = Station6502Test.standardPacks();
        var original = configured(fixture.base());
        new StationDiff(original).apply();
        var proposal = new DesignProposal(original);
        proposal.circuits(packs);
        var built = proposal.apply(original, proposal.steps);
        for (var doc : List.of(fixture.revision(true, false, 0),
                fixture.revision(true, true, 0), fixture.revision(true, true, 25))) {
            var revised = new InterlockingProject(List.of(doc), built.edits.copy());
            revised.normalize();
            var diff = new StationDiff(revised);
            assertEquals(List.of(), diff.changes);
            diff.apply();
            revised.normalize();
            var update = new DesignProposal(revised);
            update.circuits(packs);
            assertEquals(List.of(), update.steps);
            built = revised;

            // Generate afresh as well. Existing graphs could hide a missing request.
            var p = Station6502.generate(configured(doc), packs).project();
            assertEquals(List.of(), p.check());
            var rows = p.edits.graphs.values().stream().flatMap(g -> g.nodes.stream())
                    .filter(n -> n.op == LogicGraph.Op.CODE).flatMap(n -> n.rows.stream()).toList();
            assertEquals(154, rows.size());
            assertEquals(70, rows.stream().filter(row -> row.band().equals("上行")).count());
            assertEquals(doc.routes().size() - 2,
                    p.station.stockUse.values().stream().filter(use -> use.contains("乙线")).count());
            assertHu(p, "S", "XII", "上行", Set.of("5G", "6G", "11G"));
            assertHu(p, "X", "SI", "下行", Set.of("2G", "4G", "7G"));
        }
    }

    private static void assertHu(InterlockingProject p, String from, String to, String band,
                                 Set<String> tracks) {
        var trial = new DesignTrial(p);
        DesignTrial.Step step = null;
        for (int tick = 0; tick < 155; tick++) {
            if (tick == 12) AutomaticBlockTest.press(p, trial, from);
            if (tick == 15) AutomaticBlockTest.press(p, trial, to);
            step = trial.advance(p, "", null);
        }
        assertEquals(LogicGraph.Value.ON, trial.get(signalByNumber(p, from), "开放"));
        var coded = new HashSet<String>();
        step.trackCodes().forEach((id, codes) -> {
            if (!"HU".equals(codes.get(band))) return;
            coded.add(p.name(id));
            assertEquals("无码", codes.get(band.equals("上行") ? "下行" : "上行"));
        });
        assertEquals(tracks, coded);
    }

    @Test
    void splitAtSameOrOffsetCentresKeepsAllEightMainRoutesAndReleaseDelays() throws Exception {
        var fixture = new SharedQinghe();
        var basic = configured(fixture.base()).edits.basic;
        for (var doc : List.of(fixture.base(), fixture.revision(true, true, 0),
                fixture.revision(false, true, 0), fixture.revision(false, true, 50))) {
            var p = configured(doc);
            assertEquals(basic, p.edits.basic);
            var table = CbiInterlockingTable.generate(p);
            var mains = new HashSet<String>();
            for (var way : p.plan.ways.values()) {
                if (p.mainLineRank(way, true) != 0) continue;
                String from = p.plan.signals.get(way.from()).number();
                String to = p.plan.signals.get(way.to()).number();
                mains.add(from + "-" + to);
                var entry = table.routes().get(way.id());
                assertNotNull(entry);
                assertFalse(entry.shortRelease());
                assertFalse(p.shortDepartureRelease(way));
                assertEquals(Set.of("S", "XF", "XII", "SII").contains(from) ? "上行" : "下行",
                        entry.direction(), from + "-" + to);
            }
            assertEquals(Set.of("XF-XII", "X-XI", "SII-XF", "XII-S",
                    "SI-X", "XI-SF", "S-SII", "SF-SI"), mains);
        }
    }

    @Test
    void partialCoverageOfAThroatCannotEstablishAMainRoute() throws Exception {
        var p = configured(new SharedQinghe().missingThroat());
        var from = signalByNumber(p, "X");
        var to = signalByNumber(p, "XI");
        var way = p.plan.ways.values().stream()
                .filter(w -> w.from().equals(from) && w.to().equals(to)).findFirst().orElseThrow();
        assertNotEquals(0, p.mainLineRank(way, true));
    }
}
