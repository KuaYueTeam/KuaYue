package cn.kycraft.kuayue.driving.data;

import static cn.kycraft.kuayue.driving.data.LkjData.*;

import cn.kycraft.kuayue.driving.data.LkjProjectEdits.Kind;

import net.minecraft.network.chat.Component;

import java.util.*;

/** Stable field contracts shared by command decoding, forms and reference queries. */
public final class LkjRecordSchema {
    private LkjRecordSchema() {}

    public enum Type {
        TEXT,
        INTEGER,
        NUMBER,
        BOOLEAN,
        ID,
        NUMBERS,
        DIRECTION,
        LINE_DIRECTION,
        SIGNAL_KIND,
        FACILITY_KIND,
        CHOICE_KIND,
        SIGN
    }

    public enum Reference {
        NONE,
        STATION,
        SIGNAL,
        ENTRY_SIGNAL,
        EXIT_SIGNAL,
        STOCK_EXIT_SIGNAL,
        ROUTE,
        BRANCH_CHOICE,
        SIDING_CHOICE,
        CONNECTION,
        TRACK,
        CHOICE
    }

    public record Field(
            String id,
            Type type,
            boolean optional,
            String initial,
            Reference reference,
            String labelKey) {
        public List<String> choices() {
            return switch (type) {
                case DIRECTION -> List.of("FORWARD", "REVERSE");
                case LINE_DIRECTION -> List.of("UP", "DOWN");
                case SIGNAL_KIND -> List.of("ENTRY", "EXIT", "BLOCK", "CHAIN");
                case FACILITY_KIND -> List.of("CROSSING", "BRIDGE", "TUNNEL");
                case CHOICE_KIND -> List.of("BRANCH", "SIDING");
                case BOOLEAN -> List.of("false", "true");
                case SIGN -> List.of("1", "-1");
                default -> List.of();
            };
        }

        Object parse(String text) {
            if (optional && text.isBlank()) return null;
            try {
                return switch (type) {
                    case TEXT -> text;
                    case INTEGER -> Integer.valueOf(text);
                    case SIGN -> {
                        int sign = Integer.parseInt(text);
                        if (Math.abs(sign) != 1) throw new IllegalArgumentException();
                        yield sign;
                    }
                    case NUMBER -> finite(text);
                    case ID -> UUID.fromString(text);
                    case BOOLEAN -> {
                        if (!choices().contains(text)) throw new IllegalArgumentException();
                        yield Boolean.valueOf(text);
                    }
                    case DIRECTION -> Direction.valueOf(text);
                    case LINE_DIRECTION -> LineDirection.valueOf(text);
                    case SIGNAL_KIND -> SignalKind.valueOf(text);
                    case FACILITY_KIND -> FacilityKind.valueOf(text);
                    case CHOICE_KIND -> ChoiceKind.valueOf(text);
                    case NUMBERS ->
                            text.isBlank()
                                    ? List.of()
                                    : Arrays.stream(text.strip().split("\\s+"))
                                            .map(LkjRecordSchema::finite)
                                            .toList();
                };
            } catch (IllegalArgumentException invalid) {
                throw invalidField(this);
            }
        }
    }

    private static LkjWorkspace.Failure invalidField(Field field) {
        return new LkjWorkspace.Failure(
                Component.translatable(
                        "workspace.kuayue.error.field_value",
                        Component.translatable(field.labelKey())));
    }

    private static double finite(String text) {
        double value = Double.parseDouble(text);
        if (!Double.isFinite(value)) throw new IllegalArgumentException();
        return value;
    }

    private static final Map<Kind, List<Field>> FIELDS = new EnumMap<>(Kind.class);

    static {
        FIELDS.put(
                Kind.ROUTE,
                List.of(
                        field(
                                "number",
                                Type.INTEGER,
                                true,
                                "",
                                Reference.NONE,
                                "screen.kuayue.compiler.field.route.0"),
                        field(
                                "name",
                                Type.TEXT,
                                false,
                                "",
                                Reference.NONE,
                                "screen.kuayue.compiler.field.route.1"),
                        field(
                                "length",
                                Type.NUMBER,
                                false,
                                "",
                                Reference.NONE,
                                "screen.kuayue.compiler.field.route.2"),
                        field(
                                "direction",
                                Type.DIRECTION,
                                false,
                                "FORWARD",
                                Reference.NONE,
                                "screen.kuayue.compiler.field.route.3")));
        FIELDS.put(
                Kind.STATION,
                List.of(
                        field(
                                "number",
                                Type.INTEGER,
                                true,
                                "",
                                Reference.NONE,
                                "screen.kuayue.compiler.field.station.0"),
                        field(
                                "name",
                                Type.TEXT,
                                false,
                                "",
                                Reference.NONE,
                                "screen.kuayue.compiler.field.station.1"),
                        field(
                                "at",
                                Type.NUMBER,
                                false,
                                "",
                                Reference.NONE,
                                "screen.kuayue.compiler.field.station.2"),
                        field(
                                "alignmentAt",
                                Type.NUMBER,
                                false,
                                "",
                                Reference.NONE,
                                "screen.kuayue.compiler.field.station.3")));
        FIELDS.put(
                Kind.TRACK,
                List.of(
                        field(
                                "station",
                                Type.ID,
                                false,
                                "",
                                Reference.STATION,
                                "screen.kuayue.compiler.station"),
                        field(
                                "number",
                                Type.INTEGER,
                                true,
                                "",
                                Reference.NONE,
                                "screen.kuayue.compiler.track_number"),
                        field(
                                "name",
                                Type.TEXT,
                                false,
                                "",
                                Reference.NONE,
                                "screen.kuayue.compiler.track_name"),
                        field(
                                "mainLine",
                                Type.BOOLEAN,
                                false,
                                "false",
                                Reference.NONE,
                                "screen.kuayue.compiler.current_route"),
                        field(
                                "entrySignal",
                                Type.ID,
                                true,
                                "",
                                Reference.ENTRY_SIGNAL,
                                "screen.kuayue.compiler.entry_signal"),
                        field(
                                "exitSignal",
                                Type.ID,
                                true,
                                "",
                                Reference.STOCK_EXIT_SIGNAL,
                                "screen.kuayue.compiler.track_exit_signal"),
                        field(
                                "mainExitSignal",
                                Type.ID,
                                true,
                                "",
                                Reference.EXIT_SIGNAL,
                                "screen.kuayue.compiler.main_line_exit_signal"),
                        field(
                                "entryTurnoutAt",
                                Type.NUMBER,
                                true,
                                "",
                                Reference.NONE,
                                "screen.kuayue.compiler.entry_turnout_position_m"),
                        field(
                                "exitTurnoutAt",
                                Type.NUMBER,
                                true,
                                "",
                                Reference.NONE,
                                "screen.kuayue.compiler.exit_turnout_position_m"),
                        field(
                                "entryDistance",
                                Type.NUMBER,
                                true,
                                "",
                                Reference.NONE,
                                "screen.kuayue.compiler.entry_turnout_distance_m"),
                        field(
                                "exitDistance",
                                Type.NUMBER,
                                true,
                                "",
                                Reference.NONE,
                                "screen.kuayue.compiler.exit_turnout_distance_m"),
                        field(
                                "correctionDistance",
                                Type.NUMBER,
                                true,
                                "",
                                Reference.NONE,
                                "screen.kuayue.compiler.correction_distance_m"),
                        field(
                                "from",
                                Type.NUMBER,
                                true,
                                "",
                                Reference.NONE,
                                "screen.kuayue.compiler.track_start_m"),
                        field(
                                "to",
                                Type.NUMBER,
                                true,
                                "",
                                Reference.NONE,
                                "screen.kuayue.compiler.track_end_m")));
        FIELDS.put(
                Kind.MILEAGE,
                List.of(
                        field(
                                "from",
                                Type.NUMBER,
                                false,
                                "",
                                Reference.NONE,
                                "screen.kuayue.compiler.field.mileage.0"),
                        field(
                                "to",
                                Type.NUMBER,
                                false,
                                "",
                                Reference.NONE,
                                "screen.kuayue.compiler.field.mileage.1"),
                        field(
                                "kilometreAtFrom",
                                Type.NUMBER,
                                false,
                                "",
                                Reference.NONE,
                                "screen.kuayue.compiler.field.mileage.2"),
                        field(
                                "sign",
                                Type.SIGN,
                                false,
                                "1",
                                Reference.NONE,
                                "screen.kuayue.compiler.field.mileage.3")));
        FIELDS.put(
                Kind.GRADE,
                List.of(
                        field(
                                "from",
                                Type.NUMBER,
                                false,
                                "",
                                Reference.NONE,
                                "screen.kuayue.compiler.field.grade.0"),
                        field(
                                "to",
                                Type.NUMBER,
                                false,
                                "",
                                Reference.NONE,
                                "screen.kuayue.compiler.field.grade.1"),
                        field(
                                "perMille",
                                Type.NUMBER,
                                false,
                                "",
                                Reference.NONE,
                                "screen.kuayue.compiler.field.grade.2")));
        FIELDS.put(
                Kind.LIMIT,
                List.of(
                        field(
                                "from",
                                Type.NUMBER,
                                false,
                                "",
                                Reference.NONE,
                                "screen.kuayue.compiler.field.limit.0"),
                        field(
                                "to",
                                Type.NUMBER,
                                false,
                                "",
                                Reference.NONE,
                                "screen.kuayue.compiler.field.limit.1"),
                        field(
                                "kmh",
                                Type.NUMBER,
                                false,
                                "",
                                Reference.NONE,
                                "screen.kuayue.compiler.field.limit.2")));
        FIELDS.put(
                Kind.SIGNAL,
                List.of(
                        field(
                                "number",
                                Type.TEXT,
                                false,
                                "",
                                Reference.NONE,
                                "screen.kuayue.compiler.field.signal.0"),
                        field(
                                "kind",
                                Type.SIGNAL_KIND,
                                false,
                                "BLOCK",
                                Reference.NONE,
                                "screen.kuayue.compiler.field.signal.1"),
                        field(
                                "direction",
                                Type.DIRECTION,
                                false,
                                "FORWARD",
                                Reference.NONE,
                                "screen.kuayue.compiler.field.signal.2"),
                        field(
                                "at",
                                Type.NUMBER,
                                false,
                                "",
                                Reference.NONE,
                                "screen.kuayue.compiler.field.signal.3"),
                        field(
                                "station",
                                Type.ID,
                                true,
                                "",
                                Reference.STATION,
                                "screen.kuayue.compiler.station")));
        FIELDS.put(
                Kind.BOUNDARY,
                List.of(
                        field(
                                "station",
                                Type.ID,
                                false,
                                "",
                                Reference.STATION,
                                "screen.kuayue.compiler.station"),
                        field(
                                "direction",
                                Type.DIRECTION,
                                false,
                                "FORWARD",
                                Reference.NONE,
                                "screen.kuayue.compiler.field.boundary.1"),
                        field(
                                "at",
                                Type.NUMBER,
                                false,
                                "",
                                Reference.NONE,
                                "screen.kuayue.compiler.field.boundary.2")));
        FIELDS.put(
                Kind.NEUTRAL,
                List.of(
                        field(
                                "direction",
                                Type.DIRECTION,
                                false,
                                "FORWARD",
                                Reference.NONE,
                                "screen.kuayue.compiler.field.neutral.0"),
                        field(
                                "from",
                                Type.NUMBER,
                                true,
                                "",
                                Reference.NONE,
                                "screen.kuayue.compiler.field.neutral.1"),
                        field(
                                "to",
                                Type.NUMBER,
                                true,
                                "",
                                Reference.NONE,
                                "screen.kuayue.compiler.field.neutral.2"),
                        field(
                                "markers",
                                Type.NUMBERS,
                                false,
                                "",
                                Reference.NONE,
                                "screen.kuayue.compiler.field.neutral.3")));
        FIELDS.put(
                Kind.CURVE,
                List.of(
                        field(
                                "from",
                                Type.NUMBER,
                                false,
                                "",
                                Reference.NONE,
                                "screen.kuayue.compiler.field.curve.0"),
                        field(
                                "to",
                                Type.NUMBER,
                                false,
                                "",
                                Reference.NONE,
                                "screen.kuayue.compiler.field.curve.1"),
                        field(
                                "radius",
                                Type.NUMBER,
                                false,
                                "",
                                Reference.NONE,
                                "screen.kuayue.compiler.field.curve.2"),
                        field(
                                "right",
                                Type.BOOLEAN,
                                false,
                                "false",
                                Reference.NONE,
                                "screen.kuayue.compiler.field.curve.3")));
        FIELDS.put(
                Kind.FACILITY,
                List.of(
                        field(
                                "kind",
                                Type.FACILITY_KIND,
                                false,
                                "TUNNEL",
                                Reference.NONE,
                                "screen.kuayue.compiler.field.facility.0"),
                        field(
                                "name",
                                Type.TEXT,
                                false,
                                "",
                                Reference.NONE,
                                "screen.kuayue.compiler.field.facility.1"),
                        field(
                                "from",
                                Type.NUMBER,
                                false,
                                "",
                                Reference.NONE,
                                "screen.kuayue.compiler.field.facility.2"),
                        field(
                                "to",
                                Type.NUMBER,
                                false,
                                "",
                                Reference.NONE,
                                "screen.kuayue.compiler.field.facility.3")));
        FIELDS.put(
                Kind.CORRECTION,
                List.of(
                        field(
                                "signal",
                                Type.ID,
                                false,
                                "",
                                Reference.SIGNAL,
                                "screen.kuayue.compiler.linked_signal"),
                        field(
                                "at",
                                Type.NUMBER,
                                false,
                                "",
                                Reference.NONE,
                                "screen.kuayue.compiler.field.correction.1"),
                        field(
                                "direction",
                                Type.DIRECTION,
                                false,
                                "FORWARD",
                                Reference.NONE,
                                "screen.kuayue.compiler.field.correction.2"),
                        field(
                                "automatic",
                                Type.BOOLEAN,
                                false,
                                "false",
                                Reference.NONE,
                                "screen.kuayue.compiler.field.correction.3")));
        FIELDS.put(
                Kind.COMBINATION,
                List.of(
                        field(
                                "switchSignal",
                                Type.ID,
                                false,
                                "",
                                Reference.SIGNAL,
                                "screen.kuayue.compiler.switching_signal"),
                        field(
                                "branchChoice",
                                Type.ID,
                                false,
                                "",
                                Reference.BRANCH_CHOICE,
                                "screen.kuayue.compiler.branch_option"),
                        field(
                                "sidingChoice",
                                Type.ID,
                                false,
                                "",
                                Reference.SIDING_CHOICE,
                                "screen.kuayue.compiler.siding_option"),
                        field(
                                "route",
                                Type.ID,
                                false,
                                "",
                                Reference.ROUTE,
                                "screen.kuayue.compiler.entry_route"),
                        field(
                                "entryAt",
                                Type.NUMBER,
                                false,
                                "",
                                Reference.NONE,
                                "screen.kuayue.compiler.field.combination.4"),
                        field(
                                "direction",
                                Type.DIRECTION,
                                false,
                                "FORWARD",
                                Reference.NONE,
                                "screen.kuayue.compiler.field.combination.5")));
        FIELDS.put(
                Kind.CONNECTION,
                List.of(
                        field(
                                "previousSignal",
                                Type.ID,
                                false,
                                "",
                                Reference.SIGNAL,
                                "screen.kuayue.compiler.previous_signal"),
                        field(
                                "switchSignal",
                                Type.ID,
                                false,
                                "",
                                Reference.SIGNAL,
                                "screen.kuayue.compiler.switching_signal"),
                        field(
                                "kind",
                                Type.CHOICE_KIND,
                                false,
                                "BRANCH",
                                Reference.NONE,
                                "screen.kuayue.compiler.field.connection.2"),
                        field(
                                "defaultNumber",
                                Type.INTEGER,
                                false,
                                "0",
                                Reference.NONE,
                                "screen.kuayue.compiler.field.connection.3")));
        FIELDS.put(
                Kind.CHOICE,
                List.of(
                        field(
                                "connection",
                                Type.INTEGER,
                                false,
                                "",
                                Reference.CONNECTION,
                                "screen.kuayue.compiler.section"),
                        field(
                                "number",
                                Type.INTEGER,
                                true,
                                "",
                                Reference.NONE,
                                "screen.kuayue.compiler.field.choice.1"),
                        field(
                                "name",
                                Type.TEXT,
                                false,
                                "",
                                Reference.NONE,
                                "screen.kuayue.compiler.field.choice.2"),
                        field(
                                "route",
                                Type.ID,
                                false,
                                "",
                                Reference.ROUTE,
                                "screen.kuayue.compiler.entry_route"),
                        field(
                                "entryAt",
                                Type.NUMBER,
                                false,
                                "",
                                Reference.NONE,
                                "screen.kuayue.compiler.field.choice.4"),
                        field(
                                "direction",
                                Type.DIRECTION,
                                false,
                                "FORWARD",
                                Reference.NONE,
                                "screen.kuayue.compiler.field.choice.5")));
        FIELDS.put(
                Kind.BRANCH,
                List.of(
                        field(
                                "track",
                                Type.ID,
                                false,
                                "",
                                Reference.TRACK,
                                "screen.kuayue.compiler.field.branch.0"),
                        field(
                                "choice",
                                Type.ID,
                                true,
                                "",
                                Reference.CHOICE,
                                "screen.kuayue.compiler.field.branch.1"),
                        field(
                                "number",
                                Type.TEXT,
                                false,
                                "",
                                Reference.NONE,
                                "screen.kuayue.compiler.field.branch.2"),
                        field(
                                "journey",
                                Type.TEXT,
                                false,
                                "",
                                Reference.NONE,
                                "screen.kuayue.compiler.field.branch.3"),
                        field(
                                "direction",
                                Type.LINE_DIRECTION,
                                false,
                                "",
                                Reference.NONE,
                                "screen.kuayue.compiler.field.branch.4"),
                        field(
                                "signal",
                                Type.ID,
                                true,
                                "",
                                Reference.SIGNAL,
                                "screen.kuayue.compiler.field.branch.5"),
                        field(
                                "sourceAt",
                                Type.NUMBER,
                                true,
                                "",
                                Reference.NONE,
                                "screen.kuayue.compiler.field.branch.6"),
                        field(
                                "description",
                                Type.TEXT,
                                true,
                                "",
                                Reference.NONE,
                                "screen.kuayue.compiler.field.branch.7")));
    }

    private static Field field(
            String id,
            Type type,
            boolean optional,
            String initial,
            Reference reference,
            String labelKey) {
        return new Field(id, type, optional, initial, reference, labelKey);
    }

    public static List<Field> fields(Kind kind) {
        return FIELDS.get(kind);
    }

    public static Field field(Kind kind, String id) {
        return fields(kind).stream()
                .filter(f -> f.id().equals(id))
                .findFirst()
                .orElseThrow(
                        () ->
                                new LkjWorkspace.Failure(
                                        Component.translatable(
                                                "workspace.kuayue.error.unknown_field", id)));
    }

    public static Map<String, String> displayFields(Kind kind, List<String> values) {
        var fields = fields(kind);
        if (values.size() != fields.size())
            throw new LkjWorkspace.Failure(
                    Component.translatable("workspace.kuayue.error.field_count"));
        var named = new LinkedHashMap<String, String>();
        for (int i = 0; i < fields.size(); i++) named.put(fields.get(i).id(), values.get(i));
        return named;
    }

    public static Draft parse(Kind kind, Map<String, String> values) {
        var expected =
                fields(kind).stream().map(Field::id).collect(java.util.stream.Collectors.toSet());
        if (!expected.equals(values.keySet()))
            throw new LkjWorkspace.Failure(
                    Component.translatable("workspace.kuayue.error.field_set"));
        var typed = new LinkedHashMap<String, Object>();
        for (var field : fields(kind))
            typed.put(field.id(), field.parse(Objects.requireNonNull(values.get(field.id()))));
        return new Draft(kind, typed);
    }

    /** Values are parsed once at the application boundary and cannot be changed by a view. */
    public static final class Draft {
        private final Kind kind;
        private final Map<String, Object> values;

        private Draft(Kind kind, Map<String, Object> values) {
            this.kind = kind;
            this.values = Collections.unmodifiableMap(new LinkedHashMap<>(values));
        }

        public Kind kind() {
            return kind;
        }

        public String text(String id) {
            var value = values.get(field(kind, id).id());
            return value == null ? "" : value.toString();
        }

        public Integer integer(String id) {
            return (Integer) values.get(field(kind, id).id());
        }

        public Double number(String id) {
            return (Double) values.get(field(kind, id).id());
        }

        public boolean bool(String id) {
            return (Boolean) values.get(field(kind, id).id());
        }

        public UUID identity(String id) {
            return (UUID) values.get(field(kind, id).id());
        }

        public <T extends Enum<T>> T enumeration(String id, Class<T> type) {
            return type.cast(values.get(field(kind, id).id()));
        }

        @SuppressWarnings("unchecked")
        public List<Double> numbers(String id) {
            return (List<Double>) values.get(field(kind, id).id());
        }
    }

    public record Edit(Kind kind, int index, Draft draft) {
        public Edit {
            if (kind != draft.kind())
                throw new LkjWorkspace.Failure(
                        Component.translatable("workspace.kuayue.error.field_kind"));
        }
    }

    /** Named field payload carried by the existing LDLib menu request. */
    public static List<String> encode(Kind kind, int index, Map<String, String> values) {
        var result = new ArrayList<>(List.of(kind.name(), Integer.toString(index)));
        values.forEach(
                (id, value) -> {
                    field(kind, id);
                    result.add(id);
                    result.add(value);
                });
        return List.copyOf(result);
    }

    public static Edit decode(List<String> payload) {
        if (payload.size() < 2 || payload.size() % 2 != 0)
            throw new LkjWorkspace.Failure(
                    Component.translatable("workspace.kuayue.error.field_payload"));
        var kind = Kind.valueOf(payload.get(0));
        int index = Integer.parseInt(payload.get(1));
        var named = new LinkedHashMap<String, String>();
        for (int i = 2; i < payload.size(); i += 2)
            if (named.putIfAbsent(payload.get(i), payload.get(i + 1)) != null)
                throw new LkjWorkspace.Failure(
                        Component.translatable("workspace.kuayue.error.field_duplicate"));
        return new Edit(kind, index, parse(kind, named));
    }
}
