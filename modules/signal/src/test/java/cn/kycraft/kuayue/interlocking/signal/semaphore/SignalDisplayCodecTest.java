package cn.kycraft.kuayue.interlocking.signal.semaphore;

import static org.junit.jupiter.api.Assertions.*;

import cn.kycraft.kuayue.interlocking.signal.SignalConfiguration;

import com.mojang.serialization.JsonOps;

import io.netty.buffer.Unpooled;

import org.junit.jupiter.api.Test;

import java.util.List;

class SignalDisplayCodecTest {
    @Test
    void lampTestUsesBothColumnsWithoutChangingInstalledAspect() {
        var config =
                new SignalConfiguration(
                        List.of(
                                SignalConfiguration.Column.parse("L H1 | U B"),
                                SignalConfiguration.Column.parse("H2 A Z K")),
                        false,
                        true,
                        0,
                        15);
        var installed = SignalInstallationDisplay.create(config, 0);
        var preview = SignalInstallationDisplay.preview(config);
        assertEquals(15, preview.getYaw());
        for (boolean negativeX : List.of(true, false)) {
            var expected =
                    negativeX
                            ? List.of(
                                    LightType.OFF, LightType.PURPLE, LightType.BLUE, LightType.RED)
                            : List.of(
                                    LightType.WHITE,
                                    LightType.YELLOW,
                                    LightType.RED,
                                    LightType.GREEN);
            for (int i = 0; i < 4; i++) {
                assertEquals(expected.get(i), preview.getLight(i, negativeX).getType());
                assertEquals(LightType.OFF, installed.getLight(i, negativeX).getType());
            }
        }
    }

    @Test
    void zeroLiftDoesNotBecomeZeroCapacityAndFlashingSurvivesBothCodecs() {
        var original = LowerSemaphoreDisplayModel.dual(8, 3, 2);
        original.setYOffset(0);
        original.setYaw(127);
        original.setSignText("SF3");
        var light = original.getLight(0, true);
        light.setType(LightType.RED);
        light.setFlashing(true);
        light.setCycleTime(7);
        var json =
                LowerSemaphoreDisplayModel.CODEC
                        .encodeStart(JsonOps.INSTANCE, original)
                        .getOrThrow();
        assertState(LowerSemaphoreDisplayModel.CODEC.parse(JsonOps.INSTANCE, json).getOrThrow());
        var buffer = Unpooled.buffer();
        try {
            LowerSemaphoreDisplayModel.STREAM_CODEC.encode(buffer, original);
            assertState(LowerSemaphoreDisplayModel.STREAM_CODEC.decode(buffer));
        } finally {
            buffer.release();
        }
    }

    private void assertState(LowerSemaphoreDisplayModel d) {
        assertEquals(8, d.getMaxLightCount());
        assertEquals(0, d.getYOffset());
        assertEquals(3, d.getLeftCount());
        assertEquals(2, d.getRightCount());
        assertEquals("SF3", d.getSignText());
        assertEquals(127, d.getYaw());
        assertTrue(d.getLight(0, true).isFlashing());
        assertEquals(7, d.getLight(0, true).getCycleTime());
        assertEquals(LightType.RED, d.getLight(0, true).getType());
    }

    @Test
    void configurationDoesNotEnergizeLampsAndTheModelUsesTopDownEditorOrder() {
        var column = SignalConfiguration.Column.parse("L H2 U B");
        var config =
                new SignalConfiguration(
                        List.of(column, SignalConfiguration.Column.parse("H1 A")),
                        true,
                        true,
                        4,
                        45);
        var d = SignalInstallationDisplay.create(config, 90);
        assertTrue(d.isDual());
        assertTrue(d.isAlignHead());
        assertEquals(68, d.getYOffset());
        assertEquals(135, d.getYaw());
        assertEquals(2, d.getLeftCount());
        assertEquals(4, d.getRightCount());
        assertTrue(
                java.util.Arrays.stream(d.getLights()).allMatch(l -> l.getType() == LightType.OFF));
        assertEquals("H2", d.lens(2, false).code());
        assertEquals("A", d.lens(0, true).code());
    }

    @Test
    void installationMapsTheFrontLeftColumnToPositiveModelXAndGroupsToThePole() {
        var low =
                SignalInstallationDisplay.create(
                        SignalConfiguration.Preset.EXIT_SHUNT.templates.get(1).layout(), 0);
        assertEquals(2, low.getLeftCount());
        assertEquals(3, low.getRightCount());
        assertEquals("H", low.lens(0, true).code());
        assertEquals("B", low.lens(1, true).code());
        assertEquals("U", low.lens(0, false).code());
        assertEquals("K", low.lens(1, false).code());
        assertEquals("L", low.lens(2, false).code());
        var entry =
                SignalInstallationDisplay.create(
                        SignalConfiguration.Preset.ENTRY.configuration(), 0);
        assertEquals(0, entry.groupLift(0, true));
        assertEquals(3, entry.groupLift(1, true));
        assertEquals(3, entry.groupLift(2, true));
        assertEquals(6, entry.groupLift(3, true));
        assertEquals(41, entry.fullHeight(true, 7));
        assertTrue(entry.sideMounted());
        assertFalse(low.sideMounted());
        assertEquals(0, low.backboardSize(0, false));
        assertArrayEquals(new int[]{1, 2, 0, 2, 0}, java.util.stream.IntStream.range(0, 5)
                .map(i -> entry.backboardSize(i, true)).toArray());
        var box = LowerSemaphoreBoundingBox.of(entry).box();
        assertEquals(-11d / 16, box.minX);
        assertEquals(118d / 16, box.maxY);
        assertEquals(34d / 16, SemaphoreModel.headCenter(entry, 4, true).y
                - SemaphoreModel.headCenter(entry, 0, true).y);
    }
}
