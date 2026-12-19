package cn.kycraft.kuayue.interlocking.signal;

import cn.kycraft.kuayue.interlocking.signal.axle.AxleCounter;

import net.minecraft.gametest.framework.GameTestHelper;

final class AxleCounterTrace {
    static void sample(
            GameTestHelper helper,
            String backend,
            String sensor,
            AxleCounter counter,
            boolean chunkLoaded) {
        if (counter != null)
            System.out.println(
                    "AXLE_SAMPLE "
                            + helper.getTick()
                            + ","
                            + backend
                            + ","
                            + sensor
                            + ","
                            + chunkLoaded
                            + ","
                            + counter.forward()
                            + ","
                            + counter.reverse());
    }
}
