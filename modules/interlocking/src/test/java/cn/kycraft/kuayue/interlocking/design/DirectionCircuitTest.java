package cn.kycraft.kuayue.interlocking.design;

import static cn.kycraft.kuayue.interlocking.design.ChannelKey.Port.*;
import static cn.kycraft.kuayue.interlocking.design.LogicGraph.Value.*;
import static cn.kycraft.kuayue.interlocking.design.StationDesign.*;
import static org.junit.jupiter.api.Assertions.*;

import cn.kycraft.kuayue.interlocking.design.ChannelKey.Port;
import cn.kycraft.kuayue.interlocking.design.LogicGraph.Value;
import cn.kycraft.kuayue.interlocking.design.RelayExchange.*;

import org.junit.jupiter.api.Test;

import java.util.*;

class DirectionCircuitTest {
    private static final String DIM = "minecraft:overworld";

    private static LineTerminal end(Use use) {
        return new LineTerminal(new Cut(DIM, UUID.randomUUID()), UUID.randomUUID(),
                new Profile(use == Use.BOTH ? LineLayout.SINGLE : LineLayout.DOUBLE, use,
                        BlockEquipment.AUTO_FOUR, Detection.TRACK_CIRCUIT, BlockMode.AUTOMATIC, true, false));
    }

    private static final class Line implements AutomaticBlock.Interval {
        final LineTerminal a, b;
        final Map<ChannelKey, Value> drives = new HashMap<>(), readings = new HashMap<>();
        final List<AutomaticBlock> circuits;

        Line(boolean single) {
            this(end(single ? Use.BOTH : Use.OUT), end(single ? Use.BOTH : Use.IN));
        }

        Line(LineTerminal a, LineTerminal b) {
            this.a = a;
            this.b = b;
            circuits = List.of(new AutomaticBlock(new LinePorts.Link(
                    DIM, a.cut().position(), b.cut().position(), 5, 5)));
            for (var end : List.of(a, b)) {
                for (var port : List.of(LQ1, LQ2, LQ3, LQ_REST, ALLOW_CHANGE, TOTAL_AUX, RECEIVE_AUX, SEND_AUX))
                    drive(end, port, OFF);
                for (var port : List.of(FSJ, NEXT_OPEN, NEXT_ADVANCE)) drive(end, port, ON);
            }
            tick();
        }

        void drive(LineTerminal end, Port port, Value value) {
            drives.put(ChannelKey.terminal(DIM, end.terminal(), port, ChannelKey.Direction.TX), value);
        }

        @Override
        public List<AutomaticBlock> circuits() {
            return circuits;
        }

        @Override
        public List<LineTerminal> lineTerminals() {
            return List.of(a, b);
        }

        @Override
        public List<WriteContribution> collectExternalWrites() {
            return drives.entrySet().stream().map(e -> new WriteContribution(e.getKey(), e.getValue())).toList();
        }

        @Override
        public List<ReadSlot> externalReads() {
            return List.of();
        }

        @Override
        public void deliverExternal(String id, Value value) {
            fail();
        }

        void tick() {
            readings.clear();
            RelayExchange.transfer(List.of(this)).contributions().forEach((k, v) -> readings.put(k, v.getFirst()));
            assertFalse(on(a, KXJ) && on(b, KXJ));
        }

        boolean on(LineTerminal end, Port port) {
            return readings.get(ChannelKey.terminal(DIM, end.terminal(), port, ChannelKey.Direction.RX)) == ON;
        }
    }

    @Test
    void followsWithinDirectionButReversalChecksEveryBlockAndNeverQueues() {
        var line = new Line(true);
        var a = line.a;
        var b = line.b;
        line.drive(a, FSJ, OFF);
        line.tick();
        assertTrue(line.on(a, KXJ));
        assertTrue(line.on(b, RECEIVE));
        line.drive(a, FSJ, ON);
        line.drive(a, LQ_REST, ON);
        line.tick();
        assertTrue(line.on(a, SEND));
        assertFalse(line.on(a, KXJ));
        assertTrue(line.on(a, CLEAR3));
        line.drive(b, FSJ, OFF);
        line.tick();
        assertFalse(line.on(b, KXJ));
        line.drive(b, FSJ, ON);
        line.tick();
        line.drive(a, FSJ, OFF);
        line.tick();
        assertTrue(line.on(a, KXJ));
        line.drive(a, LQ_REST, OFF);
        line.drive(b, FSJ, OFF);
        line.tick();
        line.drive(a, FSJ, ON);
        line.tick();
        assertFalse(line.on(b, KXJ));
        line.drive(b, FSJ, ON);
        line.tick();
        line.drive(b, FSJ, OFF);
        line.tick();
        assertTrue(line.on(b, KXJ));
        line.drive(a, FSJ, UNKNOWN);
        line.tick();
        assertFalse(line.on(b, KXJ));
        line.drive(a, FSJ, ON);
        line.tick();
        assertFalse(line.on(b, KXJ));
    }

    @Test
    void reversalRequiresPriorConsentAndNoStandingRequestAfterConflict() {
        var line = new Line(false);
        var b = line.b;
        line.drive(b, FSJ, OFF);
        line.tick();
        line.drive(b, ALLOW_CHANGE, ON);
        line.tick();
        assertFalse(line.on(b, KXJ));
        line.drive(b, FSJ, ON);
        line.tick();
        line.drive(b, FSJ, OFF);
        line.tick();
        assertTrue(line.on(b, KXJ));
        line.drive(b, ALLOW_CHANGE, OFF);
        line.tick();
        assertTrue(line.on(b, KXJ));
    }

    @Test
    void auxiliaryDirectionNeedsTwoComplementaryOperationsWithinTwentyFiveSeconds() {
        for (int delay : List.of(499, 500)) {
            var line = new Line(true);
            line.drive(line.a, TOTAL_AUX, ON);
            line.drive(line.b, TOTAL_AUX, ON);
            line.drive(line.a, RECEIVE_AUX, ON);
            line.tick();
            line.drive(line.a, RECEIVE_AUX, OFF);
            for (int i = 1; i < delay; i++) line.tick();
            line.drive(line.b, SEND_AUX, ON);
            line.tick();
            assertEquals(delay == 499, line.on(line.b, SEND));
            assertFalse(line.on(line.b, KXJ));
        }
    }

    @Test
    void conflictingFixedDirectionsDoNotProveClearOrMasqueradeAsTrains() {
        var fixed = new Profile(LineLayout.DOUBLE, Use.OUT, BlockEquipment.AUTO_FOUR,
                Detection.TRACK_CIRCUIT, BlockMode.AUTOMATIC, false, false);
        var a = end(Use.OUT);
        var b = end(Use.OUT);
        var line = new Line(new LineTerminal(a.cut(), a.terminal(), fixed),
                new LineTerminal(b.cut(), b.terminal(), fixed));
        for (var endpoint : List.of(a, b)) {
            var key = ChannelKey.terminal(DIM, endpoint.terminal(), LQ1, ChannelKey.Direction.RX);
            assertEquals(UNKNOWN, line.readings.get(key));
            line.drive(endpoint, LQ1, ON);
            line.tick();
            assertEquals(ON, line.readings.get(key));
        }
    }

    @Test
    void cbiNeedsItsDeparturePulseWhenTheRouteLocks() {
        var a = end(Use.BOTH);
        var line = new Line(new LineTerminal(a.cut(), a.terminal(), a.profile(), true), end(Use.BOTH));
        line.drive(a, FSJ, OFF);
        line.tick();
        assertFalse(line.on(a, KXJ));
        line.drive(a, FAJ, ON);
        line.tick();
        assertFalse(line.on(a, KXJ));
        line.drive(a, FSJ, ON);
        line.tick();
        line.drive(a, FSJ, OFF);
        line.tick();
        assertTrue(line.on(a, KXJ));
        line.drive(a, FAJ, OFF);
        line.tick();
        assertTrue(line.on(a, KXJ));
    }
}
