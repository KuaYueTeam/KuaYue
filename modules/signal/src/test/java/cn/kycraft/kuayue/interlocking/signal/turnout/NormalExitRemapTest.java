package cn.kycraft.kuayue.interlocking.signal.turnout;

import static org.junit.jupiter.api.Assertions.assertEquals;

import org.junit.jupiter.api.Test;

/** Changing the logical normal exit relabels the drives but never moves the open blade. */
class NormalExitRemapTest {
    @Test
    void openExitSurvivesEveryNormalChange() {
        for (int drives = 1; drives <= 4; drives++)
            for (int from = 0; from <= drives; from++)
                for (int to = 0; to <= drives; to++)
                    for (int open = 0; open <= drives; open++) {
                        var machines = new PointMachine[drives];
                        for (int i = 0; i < drives; i++) {
                            machines[i] = new PointMachine();
                            machines[i].reseat((open <= i) != (from <= i));
                        }
                        assertEquals(open, SwitchGeometry.open(machines, from));
                        for (int i = 0; i < drives; i++)
                            machines[i].reseat((open <= i) != (to <= i));
                        assertEquals(open, SwitchGeometry.open(machines, to));
                    }
    }
}
