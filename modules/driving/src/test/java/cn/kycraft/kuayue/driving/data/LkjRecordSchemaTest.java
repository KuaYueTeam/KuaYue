package cn.kycraft.kuayue.driving.data;

import static cn.kycraft.kuayue.driving.data.LkjProjectEdits.Kind.*;

import static org.junit.jupiter.api.Assertions.*;

import org.junit.jupiter.api.Test;

import java.util.*;

class LkjRecordSchemaTest {
    @Test
    void namedCommandsIgnoreFieldOrderAndUseTheTypedEditKernel() {
        var p = LkjFilePipelineTest.project();
        var route = p.routes().getFirst().id();
        var fields = new LinkedHashMap<String, String>();
        fields.put("kmh", "45");
        fields.put("to", "450");
        fields.put("from", "0");
        var command = new LkjRecordSchema.Edit(LIMIT, 0, LkjRecordSchema.parse(LIMIT, fields));
        assertEquals(45d, command.draft().number("kmh"));
        var named = LkjProjectEdits.edit(p, route, command);
        var direct =
                LkjProjectEdits.edit(
                        p,
                        route,
                        LIMIT,
                        0,
                        java.util.Map.ofEntries(
                                java.util.Map.entry("from", "0"),
                                java.util.Map.entry("to", "450"),
                                java.util.Map.entry("kmh", "45")));
        assertEquals(direct, named);
        assertEquals(80, p.routes().getFirst().limits().getFirst().kmh());
    }

    @Test
    void allListedRecordsDecodeThroughTheirFieldContracts() {
        var p = LkjFilePipelineTest.project();
        var route = p.routes().getFirst().id();
        for (var row : LkjProjectEdits.rows(p, route)) {
            var fields = LkjRecordSchema.displayFields(row.kind(), row.values());
            var command =
                    new LkjRecordSchema.Edit(
                            row.kind(), row.index(), LkjRecordSchema.parse(row.kind(), fields));
            assertEquals(row.kind(), command.draft().kind());
        }
        for (var kind : cn.kycraft.kuayue.driving.data.LkjProjectEdits.Kind.values()) {
            var fields = LkjRecordSchema.fields(kind);
            assertEquals(
                    fields.size(),
                    fields.stream().map(LkjRecordSchema.Field::id).distinct().count());
        }
    }

    @Test
    void decoderRejectsUnknownMissingDuplicateAndInvalidTypedFields() {
        var valid = Map.of("from", "0", "to", "10", "kmh", "40");
        for (var invalid : List.of("NaN", "Infinity", "forty")) {
            var values = new HashMap<>(valid);
            values.put("kmh", invalid);
            assertThrows(
                    IllegalArgumentException.class, () -> LkjRecordSchema.parse(LIMIT, values));
        }
        assertThrows(
                IllegalArgumentException.class,
                () -> LkjRecordSchema.parse(LIMIT, Map.of("from", "0")));
        var extra = new HashMap<>(valid);
        extra.put("display name", "9");
        assertThrows(IllegalArgumentException.class, () -> LkjRecordSchema.parse(LIMIT, extra));
        assertThrows(
                IllegalArgumentException.class,
                () ->
                        LkjRecordSchema.parse(
                                CURVE,
                                Map.of("from", "0", "to", "10", "radius", "100", "right", "yes")));
    }

    @Test
    void labelsDoNotControlTypesOrEnumeratedChoices() {
        var direction = LkjRecordSchema.field(SIGNAL, "direction");
        var translated =
                new LkjRecordSchema.Field(
                        direction.id(),
                        direction.type(),
                        direction.optional(),
                        direction.initial(),
                        direction.reference(),
                        "a.completely.different.label");
        assertEquals(direction.choices(), translated.choices());
        assertEquals(LkjData.Direction.REVERSE, translated.parse("REVERSE"));
        assertEquals(
                LkjRecordSchema.Reference.STATION,
                LkjRecordSchema.field(SIGNAL, "station").reference());
    }

    @Test
    void referenceQueriesUseTheDeclaredReferenceAndCurrentStation() {
        var p = LkjFilePipelineTest.project();
        var route = p.routes().getFirst();
        var signal = new LkjProjectEdits.Row(SIGNAL, -1, "", List.of());
        var stations = LkjRecordReferences.query(p, route.id(), signal, "station", Map.of());
        assertEquals(p.stations().size() + 1, stations.size());
        assertEquals(p.stations().getFirst().id().toString(), stations.get(1).value());
        var track = new LkjProjectEdits.Row(TRACK, -1, "", List.of());
        assertTrue(
                LkjRecordReferences.query(
                                p,
                                route.id(),
                                track,
                                "entrySignal",
                                Map.of("station", p.stations().getFirst().id().toString()))
                        .isEmpty());
        var correction = new LkjProjectEdits.Row(CORRECTION, -1, "", List.of());
        assertEquals(
                route.signals().getFirst().id().toString(),
                LkjRecordReferences.query(p, route.id(), correction, "signal", Map.of())
                        .getFirst()
                        .value());
    }
}
