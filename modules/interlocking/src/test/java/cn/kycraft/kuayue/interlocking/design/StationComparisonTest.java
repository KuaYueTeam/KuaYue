package cn.kycraft.kuayue.interlocking.design;

import static org.junit.jupiter.api.Assertions.*;

import cn.kycraft.kuayue.interlocking.signal.SignalConfiguration;
import cn.kycraft.kuayue.interlocking.signal.SignalConfigurationCodec;

import org.junit.jupiter.api.Test;

import java.util.List;

class StationComparisonTest {
    private static StationDiff.Fact fact(String value) {
        return new StationDiff.Fact("id", "X", "信号机", value, "X");
    }

    @Test
    void comparePhysicalBreakPositionsAcrossJvmAndOldDrawings() {
        var column = SignalConfiguration.Column.parse("U1 L | H U2 | B");
        var signal = new SignalConfiguration(List.of(column), true, false, 0, 0);
        String value = "ENTRY/X/" + SignalConfigurationCodec.read(SignalConfigurationCodec.write(signal));
        assertTrue(value.contains("breaks=[2, 4]"));
        var proposed = fact(value);
        assertTrue(StationDiff.sameFact(fact(value.replace("[2, 4]", "[4, 2]")), proposed));
        assertFalse(StationDiff.sameFact(fact(value.replace("[2, 4]", "[1, 4]")), proposed));
        assertFalse(StationDiff.sameFact(fact(value.replace("U2", "U3")), proposed));
        assertFalse(StationDiff.sameFact(fact(value.replace("yaw=0", "yaw=90")), proposed));
    }
}
