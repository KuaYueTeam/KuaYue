package cn.kycraft.kuayue.interlocking.design;

import static org.junit.jupiter.api.Assertions.*;
import static cn.kycraft.kuayue.interlocking.design.StandardPorts.*;
import static cn.kycraft.kuayue.interlocking.design.LogicGraph.Value.*;

import cn.kycraft.kuayue.interlocking.design.CbiOperatorPackets.Command;
import cn.kycraft.kuayue.interlocking.design.CbiOperatorPackets.Op;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.phys.Vec3;
import org.junit.jupiter.api.Test;

import java.util.*;

class StationControlsTest {
    @Test
    void manualWireFollowsHardwareAndAdjacentFramesFollowPosition() {
        var index = new WireIndex();
        var host = BlockPos.ZERO;
        var far = host.east(70);
        var near = host.north();
        var frame = UUID.randomUUID();
        index.registerFrame(far, frame);
        index.registerFrame(near, UUID.randomUUID());
        index.replacePinned(host, Map.of(far, frame));
        var data = new CompoundTag();
        index.save(data);
        var restored = new WireIndex();
        restored.load(data);
        assertEquals(Set.of(near, far), restored.framesAt(host));
        restored.registerFrame(far, UUID.randomUUID());
        restored.registerFrame(near, UUID.randomUUID());
        assertEquals(Set.of(near), restored.framesAt(host));
        assertTrue(restored.hostsAt(far).isEmpty());
    }

    @Test
    void sealCountersAndRequestAreScopedToTheDeskAndHost() {
        var desk = UUID.randomUUID();
        var host = UUID.randomUUID();
        var player = UUID.randomUUID();
        var port = new ZonePort("A", Set.of("1"), Role.YZSA);
        var request = new CbiOperatorMenu.SealRequest(7, player, host,
                new Command(1, Op.LATCH, 4, port.encode(), "", true), 500, "总锁", port, false);
        var answer = new Command(1, Op.SEAL_CONFIRM, 4, "7", "888", false);
        assertTrue(request.matches(answer, player, host, 4, 499));
        assertFalse(request.matches(answer, player, host, 4, 500));
        assertFalse(request.matches(answer, player, UUID.randomUUID(), 4, 499));
        assertFalse(request.matches(answer, UUID.randomUUID(), host, 4, 499));
        assertFalse(request.matches(answer, player, host, 5, 499));
        assertFalse(CbiSeals.correct("88"));
        assertTrue(CbiSeals.correct(answer.arg2()));
        var ledger = new CbiSeals();
        ledger.record(desk, host, port, port, "总锁");
        var restored = CbiSeals.load(ledger.save(new CompoundTag(), null), null);
        restored.record(desk, host, port, port, "总锁");
        assertTrue(restored.rows(desk, host).getString(0).endsWith("2 次"));
        assertTrue(restored.rows(UUID.randomUUID(), host).isEmpty());
    }

    private static Vec3 hit(RelayPlant plant, RelayPlant.Unit desk, String key) {
        var panel = plant.plan.panels.get(desk.number());
        var surface = PanelSurface.of(desk, panel);
        var pos = panel.fixtures().stream().filter(e -> e.element().equals(key)).findFirst().orElseThrow().pos();
        var hit = desk.origin().getCenter().add(surface.x(pos.x()) - .5, .5 - surface.y(pos.y()), 0);
        assertEquals(key, surface.button(panel, desk.x(hit), desk.y(hit)).element());
        return hit;
    }

    @Test
    void removingOptionalSealDoesNotPressTheButtonAndAnotherSourceCannotBridgeADisconnectedDesk()
            throws Exception {
        var project = StandardPortAndTelemetryTest.buildQinghe6502();
        var plan = new RelayPlan(project);
        var plant = new RelayPlant(UUID.randomUUID(), "清河", "minecraft:overworld", plan);
        // Continuous pickup does not survive a power interruption. Slow release still runs.
        plant.sim.pending.put("pickup", new LogicExecution.Pending(ON, 8, 100));
        plant.sim.pending.put("release", new LogicExecution.Pending(OFF, 8, 100));
        plant.sim.interruptPickup();
        assertFalse(plant.sim.pending.containsKey("pickup"));
        assertEquals(100, plant.sim.pending.remove("release").due());

        var rack = plant.install(RelayPlant.Kind.RACK, new BlockPos(0, 64, 10), Direction.SOUTH, 2, 3);
        for (int r = 1; r < plan.racks; r++) {
            var other = plant.install(RelayPlant.Kind.RACK, new BlockPos(0, 64, 10 + 4*r), Direction.SOUTH, 2, 3);
            plant.link(other, rack, false);
        }
        var desks = new ArrayList<RelayPlant.Unit>();
        for (var panel : plan.panels) {
            var desk = plant.install(RelayPlant.Kind.DESK, new BlockPos(0, 64, -5*desks.size()),
                    Direction.SOUTH, PanelSurface.width(panel), PanelSurface.height(panel));
            desks.add(desk);
            plant.link(desk, rack, false);
        }
        for (var slot : plan.list) plant.sim.insert(slot, true);
        var cabinet = UUID.randomUUID();
        plant.attachControlSource(cabinet, rack.id(), project.panelElements.keySet());
        var sga = plan.portBindings.stream().filter(b -> b.primaryPort() instanceof SectionPort
                && b.requiresSealConfirm()).findFirst().orElseThrow().elementKey();
        var desk = desks.stream().filter(d -> plan.panels.get(d.number()).elements().containsKey(sga))
                .findFirst().orElseThrow();
        var button = hit(plant, desk, sga);
        var pin = new InterlockingProject.Page(sga, "按下");
        assertFalse(plant.sealed(desk, sga));
        assertTrue(plant.seal(desk, button));
        assertTrue(RelayPlant.load(plant.save()).sealed(desk, sga));
        plant.press(desk, button, 90, false);
        assertNotEquals(ON, plant.sim.inputs.get(pin));
        plant.press(desk, button, 91, true);
        assertFalse(plant.sealed(desk, sga));
        assertNotEquals(ON, plant.sim.inputs.get(pin));
        plant.press(desk, button, 92, false);
        assertEquals(ON, plant.sim.inputs.get(pin));
        var key = Station64DTest.buttonByName(project, "X LA");
        var main = desks.getFirst();
        plant.link(main, rack, true);
        plant.press(main, hit(plant, main, key), 100, false);
        assertNotEquals(ON, plant.sim.inputs.get(new InterlockingProject.Page(key, "按下")));
        assertTrue(plant.sourceIsland(cabinet) >= 0);
        var latch = plan.portBindings.stream().filter(b -> b.primaryPort().role() == Role.DSA)
                .findFirst().orElseThrow().elementKey();
        plant.setLatch(cabinet, latch, true);
        assertTrue(plant.isLatched(latch));
        plant.setLatch(cabinet, latch, false);
        var lp = new InterlockingProject.Page(latch, "按下");
        for (var unit : desks) plant.remove(unit);
        plant.detachControlSource(cabinet);
        assertEquals(OFF, RelayPlant.load(plant.save()).sim.inputs.get(lp));
        plant.attachControlSource(cabinet, rack.id(), project.panelElements.keySet());
        plant.remove(rack);
        assertEquals(-1, plant.sourceIsland(cabinet));
    }
}
