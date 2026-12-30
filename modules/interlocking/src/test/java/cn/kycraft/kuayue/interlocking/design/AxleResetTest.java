package cn.kycraft.kuayue.interlocking.design;

import static cn.kycraft.kuayue.interlocking.design.AxleReset.*;
import static org.junit.jupiter.api.Assertions.*;

import java.util.UUID;
import org.junit.jupiter.api.Test;

class AxleResetTest {
    private final AxleReset relay = new AxleReset();

    private boolean press(long tick, int buttons) {
        return relay.sample(tick, true, buttons, true, 0, 0, 0, 0);
    }

    @Test
    void sameEndNeverExtendsWindowOrVotesForBoth() {
        assertFalse(press(0, 0));
        assertFalse(press(1, LEFT));
        for (int t = 2; t < 261; t++) assertFalse(press(t, t % 2 == 0 ? 0 : LEFT));
        assertFalse(press(261, RIGHT));
        assertTrue(press(262, LEFT));
        assertFalse(press(263, LEFT | RIGHT));
    }

    @Test
    void withinThirteenSecondsBothOrdersAndSimultaneousAreAcceptedOnce() {
        assertFalse(press(0, 0));
        for (int t = 1; t < 260; t++) assertFalse(press(t, RIGHT));
        assertTrue(press(260, LEFT | RIGHT));
        assertFalse(press(261, LEFT | RIGHT));
        assertFalse(press(262, 0));
        assertTrue(press(263, LEFT | RIGHT));
    }

    @Test
    void continuityLossAndBalancedCountIncrementsInvalidateTheFirstVote() {
        assertFalse(press(0, 0));
        assertFalse(press(1, LEFT));
        assertFalse(press(3, RIGHT));
        assertFalse(press(4, RIGHT));
        assertFalse(press(5, LEFT));
        relay.interrupt();
        assertFalse(press(6, RIGHT));
        assertFalse(press(7, LEFT));
        assertFalse(relay.sample(8, true, RIGHT, true, 8, 0, 0, 8));
        assertFalse(relay.sample(9, true, RIGHT, true, 8, 0, 0, 8));
        assertFalse(relay.sample(10, true, LEFT, true, 8, 0, 0, 8));
        assertFalse(relay.sample(11, true, RIGHT, false, 8, 0, 0, 8));
        assertFalse(relay.sample(12, true, RIGHT, true, 8, 0, 0, 8));
    }

    @Test
    void singleEndModeRejectsOccupiedAndHeldResetAtReconnection() {
        assertFalse(relay.sample(0, false, LEFT, true, 1, 0, 0, 0));
        assertFalse(relay.sample(1, false, LEFT, true, 1, 0, 0, 0));
        assertFalse(relay.sample(2, false, RIGHT, false, 1, 0, 0, 0));
        assertTrue(relay.sample(3, false, LEFT, true, 1, 0, 0, 0));
    }

    @Test
    void trialUsesTwoIndependentConfirmationsAndRetainsHealthyOccupation() {
        var ch = ChannelKey.terminal("minecraft:overworld", UUID.randomUUID(),
                ChannelKey.Port.AXLE, ChannelKey.Direction.RX);
        var pair = new TrialCounters(ch, UUID.randomUUID(), true);
        pair.sample(0, 0);
        pair.confirm(1, 0);
        assertFalse(pair.sample(1, LEFT | RIGHT).healthy());
        assertFalse(pair.sample(2, 0).healthy());
        pair.confirm(3, 0);
        assertFalse(pair.sample(3, LEFT).healthy());
        pair.confirm(4, 1);
        assertTrue(pair.sample(4, RIGHT).clear());
        pair.pass(0, 8);
        pair.sample(5, 0);
        pair.confirm(6, 0);
        pair.confirm(6, 1);
        assertEquals(8, pair.sample(6, LEFT | RIGHT).netAxles());
    }
}
