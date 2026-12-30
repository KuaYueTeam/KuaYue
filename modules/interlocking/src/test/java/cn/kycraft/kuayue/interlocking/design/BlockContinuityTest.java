package cn.kycraft.kuayue.interlocking.design;

import static cn.kycraft.kuayue.interlocking.design.LogicGraph.Value.*;
import static cn.kycraft.kuayue.interlocking.design.Station64DTest.*;
import static cn.kycraft.kuayue.interlocking.design.StationDesign.*;
import static org.junit.jupiter.api.Assertions.*;

import java.util.List;
import org.junit.jupiter.api.Test;

class BlockContinuityTest {
    @Test
    void telemetryJoinsTheActualGateAndTheAxleUnitAfterPrint() {
        var r = buildPair(BlockEquipment.D64, true, BlockMode.SEMI_AUTO_RELEASE);
        var p = r.a();
        var plan = RelayPlanCodec.decode(RelayPlanCodec.encode(new RelayPlan(p)));
        assertNotEquals(r.gateA(), p.station.terminal(r.gateA()).id().toString());
        assertEquals(1, plan.axleBindings.size());
        var block = plan.indications().blocks().stream()
                .filter(b -> b.gateId().equals(r.gateA())).findFirst().orElseThrow();
        assertTrue(plan.indications().blocks().stream().anyMatch(b -> !b.gateId().equals(r.gateA())
                && b.lampPages().keySet().containsAll(List.of("JQD", "FQD", "JQD_R", "FZD"))));
        assertEquals(r.gateA(), block.gateId());
        assertTrue(block.lampPages().containsKey("KTXZ"));
        assertEquals(plan.axleBindings.getFirst().healthyPage(), block.axleHealthyPage());
    }

    @Test
    void f64RecordsLocalTrainEvenIfThePeerMissesItsEntireDeparture() {
        var r = buildPair(BlockEquipment.F64, false);
        var ex = exchange(r);
        var a = new DesignTrial(r.a());
        var b = new DesignTrial(r.b());
        initStationTracks(a, r.a());
        initStationTracks(b, r.b());
        tick(ex, a, b, 4);
        pressJointButton(ex, a, b, a, blockButton(r, true, "YGA"));
        pressRoute(ex, a, b, a, r.a(), "S1A", "SFA", 80);
        assertEquals(ON, read(a, r.a(), r.b1A(), "@permit"));
        a.occupation(r.firstTrackA(), ON);
        for (int i = 0; i < 9; i++) ex.stepTrials(List.of(a));
        approach(a, r.a(), ON);
        a.occupation(r.firstTrackA(), OFF);
        for (int i = 0; i < 15; i++) ex.stepTrials(List.of(a));
        tick(ex, a, b, 80);
        assertEquals(ON, read(a, r.a(), r.b1A(), "@occupied"));
        assertEquals(OFF, read(a, r.a(), r.b1A(), "@ready"));
        approach(a, r.a(), OFF);
        tick(ex, a, b, 30);
        pressJointButton(ex, a, b, a, blockButton(r, true, "YGA"));
        tick(ex, a, b, 10);
        pressRoute(ex, a, b, a, r.a(), "S1A", "SFA", 80);
        assertEquals(OFF, read(a, r.a(), lxzForSignal(r.a(), r.exitA()), "@LXJ"));
        assertEquals(OFF, read(a, r.a(), r.b1A(), "@permit"));
    }

    @Test
    void f64IdleOccupiedAndMissingStateAreDistinctOnReload() {
        var r = buildPair(BlockEquipment.F64, false);
        var plan = new RelayPlan(r.a());
        var lock = plan.indications().blocks().stream().filter(b -> b.gateId().equals(r.gateA()))
                .findFirst().orElseThrow().lampPages().get("LOCKED");
        assertNotNull(lock);
        var plant = RelayExchangeTest.installedPlant("A", plan, r.a().station.terminal(r.gateA()).id().toString());
        var idle = plant.save();
        assertEquals(OFF, RelayPlant.load(idle).sim.memory.get(lock.id()));
        plant.sim.memory.put(lock.id(), ON);
        plant.markSaveDirty();
        var busy = plant.save();
        assertEquals(ON, RelayPlant.load(busy).sim.memory.get(lock.id()));
        busy.getCompound("Values").remove(lock.id());
        assertEquals(ON, RelayPlant.load(busy).sim.memory.get(lock.id()));
    }

    @Test
    void d64NewRequestCannotCompleteAnotherPeersHandshake() {
        var r = buildPair(BlockEquipment.D64, false);
        var ex = exchange(r);
        var a = new DesignTrial(r.a());
        var b = new DesignTrial(r.b());
        initStationTracks(a, r.a());
        initStationTracks(b, r.b());
        tick(ex, a, b, 4);
        pressJointButton(ex, a, b, a, blockButton(r, true, "BSA"));
        tick(ex, a, b, 6);
        assertEquals(ON, read(a, r.a(), r.b2A(), "@ZKJ"));
        for (int i = 0; i < 6; i++) ex.stepTrials(List.of(a));
        var t = buildPair(BlockEquipment.D64, false);
        var c = new DesignTrial(t.b());
        initStationTracks(c, t.b());
        var next = new RelayExchange();
        next.pair(r.a().station.terminal(r.gateA()).id(), t.b().station.terminal(t.gateB()).id());
        tick(next, a, c, 6);
        assertEquals(OFF, read(a, r.a(), r.b2A(), "@ZKJ"));
        pressJointButton(next, a, c, c, blockButton(t, false, "BSA"));
        tick(next, a, c, 6);
        assertEquals(OFF, read(a, r.a(), r.b1A(), "@KTJ"));
        pressRoute(next, a, c, a, r.a(), "S1A", "SFA", 80);
        assertEquals(OFF, read(a, r.a(), lxzForSignal(r.a(), r.exitA()), "@LXJ"));
    }

    @Test
    void d64ResetAfterLockAndCancellationBeforeDeparture() {
        for (boolean remoteReset : List.of(true, false)) {
            var r = buildPair(BlockEquipment.D64, false);
            var ex = exchange(r);
            var a = new DesignTrial(r.a());
            var b = new DesignTrial(r.b());
            initStationTracks(a, r.a());
            initStationTracks(b, r.b());
            tick(ex, a, b, 4);
            pressJointButton(ex, a, b, a, blockButton(r, true, "BSA"));
            tick(ex, a, b, 8);
            pressJointButton(ex, a, b, b, blockButton(r, false, "BSA"));
            tick(ex, a, b, 8);
            assertEquals(ON, read(a, r.a(), r.b2A(), "@XZJ"));
            pressRoute(ex, a, b, a, r.a(), "S1A", "SFA", 80);
            String lxz = lxzForSignal(r.a(), r.exitA());
            assertEquals(ON, read(a, r.a(), lxz, "@LXJ"));
            assertEquals(OFF, read(a, r.a(), r.b2A(), "@XZJ"));
            if (remoteReset) {
                pressJointButton(ex, a, b, b, blockButton(r, false, "SGA"));
                tick(ex, a, b, 14);
                assertEquals(OFF, read(a, r.a(), r.b1A(), "@KTJ"));
                assertEquals(OFF, read(a, r.a(), r.b2A(), "@FSBJ"));
            } else {
                var zqa = AxleBlockTest.zqaButtonForSignal(r.a(), r.exitA());
                var la = buttonByName(r.a(), "S1A LA");
                a.set(zqa, "按下", ON);
                a.set(la, "按下", ON);
                tick(ex, a, b, 6);
                a.set(la, "按下", OFF);
                a.set(zqa, "按下", OFF);
                tick(ex, a, b, 90);
                assertEquals(ON, read(a, r.a(), r.b2A(), "@FSBJ"));
                assertEquals(ON, read(a, r.a(), r.b2A(), "@XZJ"));
                pressJointButton(ex, a, b, a, blockButton(r, true, "FUA"));
                tick(ex, a, b, 18);
                assertEquals(ON, read(a, r.a(), r.b1A(), "@BSJ"));
                assertEquals(ON, read(b, r.b(), r.b1B(), "@BSJ"));
            }
            assertEquals(OFF, read(a, r.a(), lxz, "@LXJ"));
        }
    }
}
