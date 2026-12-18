package cn.kycraft.kuayue.driving;

import static org.junit.jupiter.api.Assertions.*;

import org.junit.jupiter.api.Test;

class LkjCabSignalTest {
    @Test
    void onlyYellowTwoHasADigitAndItFollowsTheLamp() {
        assertTrue(LkjCabSignal.U2.hasTwo());
        assertTrue(LkjCabSignal.U2S.hasTwo());
        assertFalse(LkjCabSignal.US.hasTwo());
        assertFalse(LkjCabSignal.LS.hasTwo());
        assertFalse(LkjCabSignal.NONE.hasTwo());
        for (long tick : new long[] {0, 9, 10, 19, 20, 21}) {
            boolean on = tick % 20 < 10;
            assertEquals(
                    on ? LkjCabSignal.U.face(tick) : LkjCabSignal.NONE.face(tick),
                    LkjCabSignal.U2S.face(tick));
            assertEquals(on ? 0xff0000fc : 0xff000000, LkjCabSignal.U2S.digit(tick));
            assertEquals(0xff0000fc, LkjCabSignal.U2.digit(tick));
            assertEquals(LkjCabSignal.U2S.face(tick), LkjCabSignal.US.face(tick));
            assertEquals(
                    on ? LkjCabSignal.L.face(tick) : LkjCabSignal.NONE.face(tick),
                    LkjCabSignal.LS.face(tick));
        }
    }
}
