package cn.kycraft.kuayue.driving;

import static org.junit.jupiter.api.Assertions.*;

import cn.kycraft.kuayue.driving.data.LkjData;
import cn.kycraft.kuayue.interlocking.cbi.*;
import cn.kycraft.kuayue.interlocking.cbi.CbiInterlockingTable.*;
import cn.kycraft.kuayue.interlocking.design.StandardPorts.*;
import cn.kycraft.kuayue.interlocking.survey.SurveyRails.SignalKind;
import cn.kycraft.lattice.create.content.train.security.*;

import org.junit.jupiter.api.Test;

import java.util.*;

class CbiCabCodeTest {
    private static Map<String, String> provedCode(String direction) {
        var table = CbiInterlockingTable.empty(List.of(), Set.of("A"));
        table.addSignal(new SignalEntry("A", "X", "X", SignalKind.ENTRY,
                        List.of("H", "U", "L"), false, null, ""))
                .addSignal(new SignalEntry("A", "S", "S", SignalKind.EXIT,
                        List.of("H", "L"), false, null, ""))
                .addSection(new SectionEntry("A", "1DG", "1DG", List.of("1DG")))
                .addRoute(new RouteEntry("R", "A", "接车", true,
                        new SignalPort("A", "X", Role.LA), new SignalPort("A", "S", Role.LA),
                        "S", List.of(), List.of("1DG"), Map.of(), Map.of(), Map.of(), Set.of(),
                        List.of(), "U", "", "U", direction));
        var plan = CbiPlan.compile("甲站", "minecraft:overworld", Set.of("A"), table,
                CbiConditionHooks.EMPTY);
        var engine = new CbiRuntimeEngine(CbiPlanCodec.decodeBytes(CbiPlanCodec.encodeBytes(plan)));
        engine.setAllSectionsClear();
        engine.setAllSignalsRedProved();
        engine.requestRoute("R");
        engine.tick();
        assertTrue(engine.trackCodes("1DG").isEmpty());
        engine.setSignalOpenProved("X", "U");
        engine.tick();
        return engine.trackCodes("1DG");
    }

    @Test
    void lkjReceivesOnlyTheProvedSurveyedBand() throws Exception {
        assertTrue(provedCode("").isEmpty());
        for (var band : List.of(LkjData.LineDirection.UP, LkjData.LineDirection.DOWN)) {
            for (var direction : List.of("上行", "下行")) {
                var rig = LkjTrackCodeTest.station(160, 0);
                rig.host.signalBand(band);
                var seen = new ArrayList<LkjCabSignal>();
                rig.displayA.subscribe(LkjHostEvents.STATE, rig.host.id(),
                        e -> seen.add(e.payload().cabSignal()));
                var codes = provedCode(direction);
                assertEquals(Map.of(direction, "U"), codes);
                rig.provider.emit(TrainInputEvents.TRACK_CODES,
                        new TrainInputEvents.TrackCodes(rig.frame, codes, codes), rig.tick + 1);
                rig.cycle(0);
                boolean same = (band == LkjData.LineDirection.UP) == direction.equals("上行");
                assertEquals(same ? LkjCabSignal.U : LkjCabSignal.NONE, seen.getLast());
            }
        }
    }
}
