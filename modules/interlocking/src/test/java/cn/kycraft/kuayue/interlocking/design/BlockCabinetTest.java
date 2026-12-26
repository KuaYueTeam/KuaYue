package cn.kycraft.kuayue.interlocking.design;

import static cn.kycraft.kuayue.interlocking.design.LogicGraph.Value.*;
import static cn.kycraft.kuayue.interlocking.design.Station64DTest.*;
import static cn.kycraft.kuayue.interlocking.design.StationDesign.*;
import static org.junit.jupiter.api.Assertions.*;

import cn.kycraft.kuayue.interlocking.survey.Station6502Test;

import cn.kycraft.kuayue.interlocking.cbi.CbiPlant;
import net.minecraft.core.BlockPos;
import java.util.*;

import org.junit.jupiter.api.Test;

public class BlockCabinetTest {
    @Test
    void indoorOnlyUsesActualBlockRelaysAndNoStationOutputs() throws Exception {
        for (var mode : List.of(BlockMode.SEMI_AUTOMATIC, BlockMode.SEMI_AUTO_RELEASE,
                BlockMode.AUTO_INTERSTATION)) {
            var rig = buildPair(BlockEquipment.D64, mode != BlockMode.SEMI_AUTOMATIC, mode);
            var p = Station6502.blockCabinet(rig.a(), Station6502Test.standardPacks());
            var job = RelayEquipment.planPrint(p);
            var plan = RelayPlanCodec.decode(RelayPlanCodec.encode(job.plan()));
            assertEquals(1, job.sheetCount());
            assertFalse(job.includesDesk());
            assertTrue(plan.outputs.isEmpty());
            assertTrue(plan.panels.isEmpty());
            assertEquals(List.of(p.station.terminal(rig.gateA()).id().toString()), plan.terminals);
            assertFalse(plan.list.isEmpty());
            var block = plan.indications().blocks().getFirst();
            assertEquals(rig.gateA(), block.gateId());
            assertTrue(block.lampPages().keySet().containsAll(
                    List.of("FBD_G", "JBD_R", "KTJ", "XZJ", "FSBJ_FB", "KTXZ")));
            assertEquals(mode != BlockMode.SEMI_AUTOMATIC, block.axleHealthyPage() != null);
            assertFalse(rig.a().edits.panels.isEmpty());
        }
    }

    public static final class Rack {
        private final RelayPlant rack;
        private final String gate;
        private final UUID id;
        private final InterlockingProject.Page pulse;
        private long tick;
        public boolean connected = true;

        public Rack(InterlockingProject raw, Collection<CombinationTemplate.Pack> standard, String gate) {
            this.gate = gate;
            var p = Station6502.blockCabinet(raw, standard);
            var plan = RelayPlanCodec.decode(RelayPlanCodec.encode(RelayEquipment.planPrint(p).plan()));
            id = p.station.terminal(gate).id();
            rack = RelayExchangeTest.installedPlant("A", plan, id.toString());
            RelayExchangeTest.restoreField(rack);
            pulse = new InterlockingProject.Page(instanceByName(p, "64D B1 SFA"), "@ZDJ");
        }

        public void register(RelayExchange ex) {
            ex.register(rack);
        }

        public void sample(CbiPlant cbi) {
            sample(cbi, new BlockPos(0, 64, 4), this);
        }

        public void sample(CbiPlant cbi, BlockPos frame, Rack... sources) {
            cbi.engine.blockGate(gate).orElseThrow().receive(null);
            var plants = Arrays.stream(sources).map(source -> source.rack).toList();
            var contact = new BlockCabinet(plants, Map.of(cbi, Set.of(frame)));
            contact.transfer(connected ? Set.of(id) : Set.of());
        }

        public boolean sending() {
            return rack.sim.memory.get(pulse.id()) == ON;
        }

        public void tick() {
            rack.sim.tick(tick++);
            assertEquals("", rack.sim.fault);
        }
    }
}
