package cn.kycraft.kuayue.interlocking.signal;

import static org.junit.jupiter.api.Assertions.*;

import org.junit.jupiter.api.Test;

import java.util.List;

class SignalConfigurationTest {
    @Test
    void flashingIsAModifierOfAnExistingGroundLens() {
        var column = SignalConfiguration.Column.parse("us LS | 2uS H2 K");
        assertEquals("US LS | U2S H2 K", column.codes());
        var lamp = column.lamps().get(2);
        assertTrue(lamp.flashing());
        assertEquals(SignalConfiguration.Color.U, lamp.color());
        assertEquals("U2", lamp.id());
        assertEquals("2", lamp.number());
        assertEquals("U3S", lamp.withNumber("3").code());
        assertEquals("U2", lamp.withFlashing(false).code());
        assertEquals("US", lamp.withNumber("").code());
        var layout = new SignalConfiguration(List.of(column), false, false, 0, 0);
        assertEquals(layout, SignalConfigurationCodec.read(SignalConfigurationCodec.write(layout)));
        for (var invalid : List.of("KS", "XS", "USS", "US2", "S", "U0S"))
            assertThrows(
                    IllegalArgumentException.class, () -> new SignalConfiguration.Lamp(invalid));
        assertThrows(
                IllegalArgumentException.class,
                () ->
                        new SignalConfiguration(
                                List.of(SignalConfiguration.Column.parse("U2 U2S")),
                                false,
                                false,
                                0,
                                0));
    }

    @Test
    void lampCodesExpressColorAndUniqueIdentityNotAspect() {
        assertEquals(new SignalConfiguration.Lamp("U2"), new SignalConfiguration.Lamp("2u"));
        assertEquals(SignalConfiguration.Color.H, new SignalConfiguration.Lamp("H2").color());
        assertThrows(IllegalArgumentException.class, () -> new SignalConfiguration.Lamp("LU"));
        assertThrows(IllegalArgumentException.class, () -> new SignalConfiguration.Lamp("H0"));
        assertThrows(
                IllegalArgumentException.class,
                () ->
                        new SignalConfiguration(
                                List.of(SignalConfiguration.Column.parse("H H")),
                                true,
                                false,
                                0,
                                0));
        assertThrows(
                IllegalArgumentException.class,
                () ->
                        new SignalConfiguration(
                                List.of(
                                        SignalConfiguration.Column.parse("H"),
                                        SignalConfiguration.Column.parse("H")),
                                true,
                                false,
                                0,
                                0));
        var c =
                new SignalConfiguration(
                        List.of(SignalConfiguration.Column.parse("H1 H2 X")), false, true, 24, -90);
        assertEquals(270, c.yaw());
        assertEquals(c, SignalConfigurationCodec.read(SignalConfigurationCodec.write(c)));
    }

    @Test
    void eachPresetAndEditedColumnOrderSurvivesPersistence() {
        for (var p : SignalConfiguration.Preset.values()) {
            var c = p.configuration();
            assertEquals(c, SignalConfigurationCodec.read(SignalConfigurationCodec.write(c)));
        }
        var columns =
                new java.util.ArrayList<>(
                        List.of(
                                SignalConfiguration.Column.parse("L H2 B"),
                                SignalConfiguration.Column.parse("U1 U2")));
        var c = new SignalConfiguration(columns, false, false, 8, 180);
        columns.clear();
        assertEquals(2, c.columns().size());
        assertEquals(
                "L H2 B",
                SignalConfigurationCodec.read(SignalConfigurationCodec.write(c))
                        .columns()
                        .getFirst()
                        .codes());
    }

    @Test
    void presetsPreserveTheHousingAndAspectDistinction() {
        var entry = SignalConfiguration.Preset.ENTRY.configuration();
        assertEquals("U1 L | H U2 | B", entry.columns().getFirst().codes());
        assertEquals(java.util.Set.of(2, 4), entry.columns().getFirst().breaks());
        assertTrue(entry.highPost());
        var exit = SignalConfiguration.Preset.EXIT;
        assertEquals("L H U", exit.configuration().columns().getFirst().codes());
        var combined = SignalConfiguration.Preset.EXIT_SHUNT;
        assertEquals("L H | U B", combined.configuration().columns().getFirst().codes());
        var dwarf = combined.templates.get(1).layout();
        assertFalse(dwarf.highPost());
        assertFalse(dwarf.alignTop());
        assertEquals(
                List.of("L K U", "B H"),
                dwarf.columns().stream().map(SignalConfiguration.Column::codes).toList());
        var passing = SignalConfiguration.Preset.PASSING.templates;
        assertEquals(
                List.of("L H U", "U L H", "L H"),
                passing.stream().map(t -> t.layout().columns().getFirst().codes()).toList());
        for (var type : SignalConfiguration.Preset.values())
            for (var t : type.templates) {
                assertEquals(
                        t.layout(),
                        SignalConfigurationCodec.read(SignalConfigurationCodec.write(t.layout())));
            }
        assertThrows(
                IllegalArgumentException.class, () -> SignalConfiguration.Column.parse("U | | H"));
        assertThrows(
                IllegalArgumentException.class, () -> SignalConfiguration.Column.parse("L H |"));
    }

    @Test
    void exitChoicesShareOneInstallationWithoutChangingOtherSignalTypes() {
        var exit = SignalConfiguration.Preset.EXIT;
        var combined = SignalConfiguration.Preset.EXIT_SHUNT;
        assertEquals(List.of(exit, combined), exit.choices());
        for (var preset : SignalConfiguration.Preset.values())
            if (preset != exit && preset != combined) assertEquals(List.of(preset), preset.choices());
        var installed = new SignalConfiguration(exit.configuration().columns(), true, false, 12, 75);
        for (var choice : exit.choices()) {
            for (var template : choice.templates) {
                var value = template.applyTo(installed);
                var saved = SignalConfigurationCodec.read(SignalConfigurationCodec.write(value));
                assertEquals(12, saved.lift());
                assertEquals(75, saved.yaw());
                assertEquals(
                        choice == combined,
                        saved.columns().stream()
                                .flatMap(c -> c.lamps().stream())
                                .anyMatch(l -> l.id().equals("B")));
                assertEquals(template.title(), exit.describe(saved));
            }
        }
        assertTrue(combined.templates.contains(SignalConfiguration.Template.DUAL_EXIT_SHUNT));
        assertEquals(
                "L1 H | U L2 | B",
                SignalConfiguration.Template.DUAL_EXIT_SHUNT.layout().columns().getFirst().codes());
    }

    @Test
    void presetNamesIdentifyTheServiceAndSignalWithoutCountingLampsAsAspects() {
        var names = new java.util.HashSet<String>();
        for (var preset : SignalConfiguration.Preset.values()) {
            for (var template : preset.templates) {
                var title = template.title();
                assertTrue(names.add(title), title);
                assertTrue(title.contains(preset.title), title);
                var value = template.layout();
                assertTrue(title.contains(value.highPost() ? "高柱" : "矮型"), title);
                assertEquals(title, preset.describe(value));
                var codes = value.columns().stream().map(SignalConfiguration.Column::codes).toList();
                // The same four-aspect service can have three lenses, a shunt lens or two greens.
                var conventional = switch (codes.getFirst()) {
                    case "U L H", "U L | H B", "U L", "U L1 | H L2" -> "三显示自动闭塞";
                    case "L H", "L H B", "L1 H L2" -> "二显示 · 半自动/自动站间闭塞";
                    default -> "";
                };
                if (!conventional.isEmpty())
                    assertTrue(title.startsWith("[普速] " + conventional), title);
                else {
                    assertFalse(title.contains("[普速]"), title);
                    if (preset == SignalConfiguration.Preset.SHUNT) assertTrue(title.contains("二显示"));
                    else if (preset == SignalConfiguration.Preset.ENTRY) assertTrue(title.contains("含引导"));
                    else assertTrue(title.startsWith("四显示自动闭塞"), title);
                }
            }
        }
    }

    @Test
    void corruptNbtTagFallsBackWithoutThrowing() {
        var tag = new net.minecraft.nbt.CompoundTag();
        tag.putString("Columns", "not-a-list");
        var fallback = SignalConfiguration.Preset.EXIT.configuration();
        assertEquals(fallback, SignalConfigurationCodec.read(tag, fallback));
        assertEquals(
                SignalConfiguration.Preset.ENTRY.configuration(),
                SignalConfigurationCodec.read(tag));
    }

    @Test
    void changingConfiguredSignalLayoutClearsStaleLevelsWhileIdenticalLayoutPreservesThem() {
        var signal =
                new ConfiguredSignal(SignalConfiguration.Preset.ENTRY) {};
        var original = signal.configuration();
        signal.levels(java.util.Map.of("L", 100, "U2", 100));

        // Re-applying an identical layout (e.g. signal number edit only) preserves live aspects.
        signal.configuration(
                new SignalConfiguration(
                        original.columns(),
                        original.highPost(),
                        original.alignTop(),
                        original.lift(),
                        original.yaw(),
                        original.division(),
                        original.indicator()));
        assertEquals(java.util.Map.of("L", 100, "U2", 100), signal.levels());

        // Removing U2 / switching layout clears levels immediately so stale L cannot render alone.
        signal.configuration(SignalConfiguration.Preset.EXIT.configuration());
        assertTrue(signal.levels().isEmpty());
    }

    @Test
    void raisingOrRotatingMastDoesNotDisconnectTheHead() {
        var head = new ConfiguredSignal(SignalConfiguration.Preset.ENTRY) {};
        var initial = head.configuration();
        head.levels(java.util.Map.of("H", 100));
        head.configuration(new SignalConfiguration(initial.columns(), false, false, 8, 90));
        assertEquals(100, head.levels().get("H"));
        head.configuration(SignalConfiguration.Preset.SHUNT.configuration());
        assertTrue(head.levels().isEmpty());
    }
}
