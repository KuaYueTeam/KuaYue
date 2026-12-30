package cn.kycraft.kuayue.interlocking.signal.semaphore;

import static org.junit.jupiter.api.Assertions.*;

import cn.kycraft.kuayue.interlocking.signal.*;

import org.junit.jupiter.api.Test;

import java.util.*;

class IndicatorMountTest {
    @Test
    void aDarkLowerRowReservesClearanceOnDwarfsOnly() {
        var levels =
                Map.of(
                        RouteIndicator.lens(0),
                        0,
                        RouteIndicator.lens(1),
                        100,
                        RouteIndicator.lens(2),
                        0,
                        RouteIndicator.lens(4),
                        0);
        for (boolean high : List.of(false, true)) {
            var conf =
                    new SignalConfiguration(
                            List.of(SignalConfiguration.Column.parse("L H U")), high, false, 3, 0);
            var d = SignalInstallationDisplay.create(conf, 0).levels(levels);
            assertEquals(23, d.indicatorMask());
            assertEquals(0, d.indicatorIntensity(0));
            assertEquals(1, d.indicatorIntensity(1));
            assertEquals(high ? 67 : 13, d.getYOffset());
            var preview = SignalInstallationDisplay.preview(conf, RouteIndicator.fitted(levels));
            assertEquals(d.getYOffset(), preview.getYOffset());
            assertEquals(1, preview.indicatorIntensity(4));
            d.levels(Map.of());
            assertEquals(0, d.indicatorMask());
            assertEquals(high ? 67 : 3, d.getYOffset());
        }
    }

    @Test
    void installationSurvivesThePaperAndPresetRoundTrip() {
        for (int i = -1; i <= 7; i++) {
            var value =
                    new SignalConfiguration(
                            List.of(SignalConfiguration.Column.parse("L H")),
                            false,
                            false,
                            0,
                            0,
                            false,
                            i);
            assertEquals(
                    value, SignalConfigurationCodec.read(SignalConfigurationCodec.write(value)));
            assertEquals(
                    i, SignalConfiguration.Template.DUAL_EXIT_SHUNT.applyTo(value).indicator());
        }
        var tag = SignalConfigurationCodec.write(SignalConfiguration.Preset.EXIT.configuration());
        assertFalse(tag.contains("RouteIndicator"));
        assertEquals(SignalConfiguration.AUTO, SignalConfigurationCodec.read(tag).indicator());
    }
}
