package cn.kycraft.kuayue.driving.data;

import static cn.kycraft.kuayue.driving.data.LkjData.*;

import cn.kycraft.kuayue.driving.survey.LkjLineMap.Vertex;
import cn.kycraft.kuayue.interlocking.survey.SurveyDocumentCodec;
import cn.kycraft.kuayue.storage.RailwayNbt;
import cn.kycraft.kuayue.storage.WorkFiles;

import net.minecraft.nbt.*;
import net.minecraft.world.phys.Vec3;

import java.io.*;
import java.util.*;
import java.util.function.Function;

/**
 * The only persistent representation of compilation projects, card directories and runtime files.
 */
public final class LkjDataCodec {
    private LkjDataCodec() {}

    /** Minimum set needed by the host and duty desk, independent of the optional receiver. */
    public static final List<String> FILES = List.of("2KDATA.ZMB", "2KDATA.XLB", "2KDATA.DAT");
    /** Independently transferable positioning file on the host. */
    public static final String GPS_FILE = "GPS2000.DAT";
    static final List<String> OUTPUT_FILES =
            java.util.stream.Stream.concat(FILES.stream(), java.util.stream.Stream.of(GPS_FILE)).toList();

    // The first disk release predated format tags. An explicit, unrecognised format is never guessed.
    private static final int LINE_VERSION = 2;
    private static final int GPS_VERSION = 1;
    private static final int PROJECT_VERSION = 4;
    // Match the survey reader for projects with embedded drawings, independently of vehicle files.
    private static final long PROJECT_BUDGET = 256L << 20;

    private static ListTag elements(CompoundTag owner, String key, int type) {
        required(owner, key, Tag.TAG_LIST);
        var values = (ListTag) owner.get(key);
        if (!values.isEmpty() && values.getElementType() != type)
            throw new IllegalArgumentException("列表元素类型错误: " + key);
        return values;
    }

    private static void required(CompoundTag t, String k, int type) {
        if (!t.contains(k, type)) throw new IllegalArgumentException("缺少或无效字段: " + k);
    }

    private static UUID uuid(CompoundTag t, String k) {
        if (!t.hasUUID(k)) throw new IllegalArgumentException("无效身份: " + k);
        return t.getUUID(k);
    }

    private static String string(CompoundTag t, String k) {
        required(t, k, Tag.TAG_STRING);
        return t.getString(k);
    }

    private static double number(CompoundTag t, String k) {
        required(t, k, Tag.TAG_ANY_NUMERIC);
        return t.getDouble(k);
    }

    private static int integer(CompoundTag t, String k) {
        required(t, k, Tag.TAG_INT);
        return t.getInt(k);
    }

    private static boolean bool(CompoundTag t, String k) {
        required(t, k, Tag.TAG_BYTE);
        return t.getBoolean(k);
    }

    private static <T> ListTag list(Collection<T> values, Function<T, ? extends Tag> encoder) {
        var list = new ListTag();
        values.forEach(v -> list.add(encoder.apply(v)));
        return list;
    }

    private static <T> List<T> list(CompoundTag t, String key, Function<CompoundTag, T> decoder) {
        return elements(t, key, Tag.TAG_COMPOUND).stream()
                .map(CompoundTag.class::cast)
                .map(decoder)
                .toList();
    }

    private static List<Double> doubles(CompoundTag t, String key) {
        return elements(t, key, Tag.TAG_DOUBLE).stream()
                .map(v -> ((NumericTag) v).getAsDouble())
                .toList();
    }

    public static byte[] compress(CompoundTag t) throws IOException {
        var out = new ByteArrayOutputStream();
        NbtIo.writeCompressed(t, out);
        return out.toByteArray();
    }

    public static CompoundTag decompress(byte[] bytes) throws IOException {
        return NbtIo.readCompressed(
                new ByteArrayInputStream(bytes), NbtAccounter.create(32L * 1024 * 1024));
    }

    public static byte[] encodeProject(Project p) throws IOException {
        var tag = writeProject(p);
        if (tag.sizeInBytes() > PROJECT_BUDGET) throw new IOException("DMKF2000 工程过大，无法保存");
        return compress(tag);
    }

    public static Project decodeProject(byte[] bytes) throws IOException {
        return readProject(NbtIo.readCompressed(
                new ByteArrayInputStream(bytes), NbtAccounter.create(PROJECT_BUDGET)));
    }

    public static CompoundTag writeStation(Station v) {
        var t = new CompoundTag();
        t.putUUID("id", v.id());
        t.putInt("number", v.number());
        t.putString("name", v.name());
        return t;
    }

    public static Station readStation(CompoundTag t) {
        return new Station(uuid(t, "id"), integer(t, "number"), string(t, "name"));
    }

    public static CompoundTag writeMileage(Mileage v) {
        var t = new CompoundTag();
        t.putDouble("from", v.from());
        t.putDouble("to", v.to());
        t.putDouble("kilometreAtFrom", v.kilometreAtFrom());
        t.putInt("sign", v.sign());
        return t;
    }

    public static Mileage readMileage(CompoundTag t) {
        return new Mileage(
                number(t, "from"),
                number(t, "to"),
                number(t, "kilometreAtFrom"),
                integer(t, "sign"));
    }

    public static CompoundTag writeGrade(Grade v) {
        var t = new CompoundTag();
        t.putDouble("from", v.from());
        t.putDouble("to", v.to());
        t.putDouble("perMille", v.perMille());
        return t;
    }

    public static Grade readGrade(CompoundTag t) {
        return new Grade(number(t, "from"), number(t, "to"), number(t, "perMille"));
    }

    public static CompoundTag writeSpeedLimit(SpeedLimit v) {
        var t = new CompoundTag();
        t.putDouble("from", v.from());
        t.putDouble("to", v.to());
        t.putDouble("kmh", v.kmh());
        return t;
    }

    public static SpeedLimit readSpeedLimit(CompoundTag t) {
        return new SpeedLimit(number(t, "from"), number(t, "to"), number(t, "kmh"));
    }

    public static CompoundTag writeCurve(Curve v) {
        var t = new CompoundTag();
        t.putUUID("id", v.id());
        t.putDouble("from", v.from());
        t.putDouble("to", v.to());
        t.putDouble("radius", v.radius());
        t.putBoolean("right", v.right());
        return t;
    }

    public static Curve readCurve(CompoundTag t) {
        return new Curve(
                uuid(t, "id"),
                number(t, "from"),
                number(t, "to"),
                number(t, "radius"),
                bool(t, "right"));
    }

    public static CompoundTag writeSignal(Signal v) {
        var t = new CompoundTag();
        if (v.sourceSignalId() != null) t.putUUID("sourceSignal", v.sourceSignalId());
        t.putString("huAdvance", v.huAdvance().name());
        t.putUUID("id", v.id());
        t.putString("number", v.number());
        t.putString("kind", v.kind().name());
        t.putString("direction", v.direction().name());
        t.putDouble("at", v.at());
        if (v.stationId() != null) t.putUUID("stationId", v.stationId());
        return t;
    }

    public static Signal readSignal(CompoundTag t) {
        return new Signal(
                uuid(t, "id"),
                string(t, "number"),
                SignalKind.valueOf(string(t, "kind")),
                Direction.valueOf(string(t, "direction")),
                number(t, "at"),
                optionalUuid(t, "stationId"), optionalUuid(t, "sourceSignal"),
                HuAdvance.valueOf(string(t, "huAdvance")));
    }

    public static CompoundTag writeStationPoint(StationPoint v) {
        var t = new CompoundTag();
        t.putUUID("stationId", v.stationId());
        t.putDouble("at", v.at());
        t.putDouble("alignmentAt", v.alignmentAt());
        if (v.alignmentSignalId() != null) t.putUUID("alignmentSignalId", v.alignmentSignalId());
        return t;
    }

    public static StationPoint readStationPoint(CompoundTag t) {
        return new StationPoint(
                uuid(t, "stationId"),
                number(t, "at"),
                number(t, "alignmentAt"),
                optionalUuid(t, "alignmentSignalId"));
    }

    public static CompoundTag writeBoundary(Boundary v) {
        var t = new CompoundTag();
        t.putUUID("id", v.id());
        t.putUUID("stationId", v.stationId());
        t.putString("direction", v.direction().name());
        t.putDouble("at", v.at());
        return t;
    }

    public static Boundary readBoundary(CompoundTag t) {
        return new Boundary(
                uuid(t, "id"),
                uuid(t, "stationId"),
                Direction.valueOf(string(t, "direction")),
                number(t, "at"));
    }

    public static CompoundTag writeNeutralSection(NeutralSection v) {
        var t = new CompoundTag();
        t.putUUID("id", v.id());
        t.putString("direction", v.direction().name());
        if (v.from() != null) t.putDouble("from", v.from());
        if (v.to() != null) t.putDouble("to", v.to());
        t.put("markers", list(v.markers(), DoubleTag::valueOf));
        return t;
    }

    public static NeutralSection readNeutralSection(CompoundTag t) {
        return new NeutralSection(
                uuid(t, "id"),
                Direction.valueOf(string(t, "direction")),
                t.contains("from") ? number(t, "from") : null,
                t.contains("to") ? number(t, "to") : null,
                doubles(t, "markers"));
    }

    public static CompoundTag writeFacility(Facility v) {
        var t = new CompoundTag();
        t.putUUID("id", v.id());
        t.putString("kind", v.kind().name());
        t.putString("name", v.name());
        t.putDouble("from", v.from());
        t.putDouble("to", v.to());
        return t;
    }

    public static Facility readFacility(CompoundTag t) {
        return new Facility(
                uuid(t, "id"),
                FacilityKind.valueOf(string(t, "kind")),
                string(t, "name"),
                number(t, "from"),
                number(t, "to"));
    }

    public static CompoundTag writeCorrection(Correction v) {
        var t = new CompoundTag();
        t.putUUID("id", v.id());
        t.putUUID("signalId", v.signalId());
        t.putDouble("at", v.at());
        t.putString("direction", v.direction().name());
        t.putBoolean("automatic", v.automatic());
        return t;
    }

    public static Correction readCorrection(CompoundTag t) {
        return new Correction(
                uuid(t, "id"),
                uuid(t, "signalId"),
                number(t, "at"),
                Direction.valueOf(string(t, "direction")),
                bool(t, "automatic"));
    }

    public static CompoundTag writeChoice(Choice v) {
        var t = new CompoundTag();
        if (v.targetSignalId() != null) t.putUUID("targetSignal", v.targetSignalId());
        t.putUUID("id", v.id());
        t.putInt("number", v.number());
        t.putString("name", v.name());
        t.putUUID("routeId", v.routeId());
        t.putDouble("entryAt", v.entryAt());
        t.putString("direction", v.direction().name());
        return t;
    }

    public static Choice readChoice(CompoundTag t) {
        return new Choice(
                uuid(t, "id"),
                integer(t, "number"),
                string(t, "name"),
                uuid(t, "routeId"),
                number(t, "entryAt"),
                Direction.valueOf(string(t, "direction")), optionalUuid(t, "targetSignal"));
    }

    public static CompoundTag writeConnection(Connection v) {
        var t = new CompoundTag();
        t.putUUID("id", v.id());
        if (v.signalled()) {
            if (v.previousSignalId() != null) t.putUUID("previousSignalId", v.previousSignalId());
            t.putUUID("switchSignalId", v.switchSignalId());
        }
        if (v.leaving() != null) t.putString("leaving", v.leaving().name());
        t.putString("kind", v.kind().name());
        if (v.defaultChoiceId() != null) t.putUUID("defaultChoiceId", v.defaultChoiceId());
        t.put("choices", list(v.choices(), LkjDataCodec::writeChoice));
        return t;
    }

    public static Connection readConnection(CompoundTag t) {
        return new Connection(
                uuid(t, "id"),
                t.hasUUID("previousSignalId") ? uuid(t, "previousSignalId") : null,
                t.hasUUID("switchSignalId") ? uuid(t, "switchSignalId") : null,
                ChoiceKind.valueOf(string(t, "kind")),
                t.hasUUID("defaultChoiceId") ? uuid(t, "defaultChoiceId") : null,
                list(t, "choices", LkjDataCodec::readChoice),
                t.contains("leaving") ? Direction.valueOf(string(t, "leaving")) : null);
    }

    public static CompoundTag writeJourney(Journey v) {
        var t = new CompoundTag();
        t.putUUID("id", v.id());
        t.putInt("number", v.number());
        t.putString("name", v.name());
        if (v.reverseOf() != null) t.putUUID("reverseOf", v.reverseOf());
        if (v.upRouteId() != null) t.putUUID("upRouteId", v.upRouteId());
        if (v.downRouteId() != null) t.putUUID("downRouteId", v.downRouteId());
        return t;
    }

    public static Journey readJourney(CompoundTag t) {
        return new Journey(
                uuid(t, "id"),
                integer(t, "number"),
                string(t, "name"),
                optionalUuid(t, "upRouteId"),
                optionalUuid(t, "downRouteId"),
                optionalUuid(t, "reverseOf"));
    }

    private static UUID optionalUuid(CompoundTag t, String key) {
        return t.contains(key) ? uuid(t, key) : null;
    }

    private static Double optionalNumber(CompoundTag t, String key) {
        return t.contains(key) ? number(t, key) : null;
    }

    public static CompoundTag writeTrack(Track v) {
        var t = new CompoundTag();
        t.putUUID("id", v.id());
        t.putUUID("stockId", v.stockId());
        t.putUUID("stationId", v.stationId());
        t.putInt("number", v.number());
        t.putString("name", v.name());
        t.putBoolean("mainLine", v.mainLine());
        if (v.pathRouteId() != null) t.putUUID("pathRouteId", v.pathRouteId());
        if (v.entrySignalId() != null) t.putUUID("entrySignalId", v.entrySignalId());
        if (v.exitSignalId() != null) t.putUUID("exitSignalId", v.exitSignalId());
        if (v.mainExitSignalId() != null) t.putUUID("mainExitSignalId", v.mainExitSignalId());
        if (v.entryTurnoutAt() != null) t.putDouble("entryTurnoutAt", v.entryTurnoutAt());
        if (v.exitTurnoutAt() != null) t.putDouble("exitTurnoutAt", v.exitTurnoutAt());
        if (v.entryDistance() != null) t.putDouble("entryDistance", v.entryDistance());
        if (v.exitDistance() != null) t.putDouble("exitDistance", v.exitDistance());
        if (v.correctionDistance() != null)
            t.putDouble("correctionDistance", v.correctionDistance());
        if (v.from() != null) t.putDouble("from", v.from());
        if (v.to() != null) t.putDouble("to", v.to());
        return t;
    }

    public static Track readTrack(CompoundTag t) {
        return new Track(
                uuid(t, "id"),
                uuid(t, "stockId"),
                uuid(t, "stationId"),
                integer(t, "number"),
                string(t, "name"),
                bool(t, "mainLine"),
                optionalUuid(t, "entrySignalId"),
                optionalUuid(t, "exitSignalId"),
                optionalUuid(t, "mainExitSignalId"),
                optionalNumber(t, "entryTurnoutAt"),
                optionalNumber(t, "exitTurnoutAt"),
                optionalNumber(t, "entryDistance"),
                optionalNumber(t, "exitDistance"),
                optionalNumber(t, "correctionDistance"),
                optionalNumber(t, "from"),
                optionalNumber(t, "to"),
                optionalUuid(t, "pathRouteId"));
    }

    public static CompoundTag writeCombinedChoice(CombinedChoice v) {
        var t = new CompoundTag();
        t.putUUID("switchSignalId", v.switchSignalId());
        t.putUUID("branchChoiceId", v.branchChoiceId());
        t.putUUID("sidingChoiceId", v.sidingChoiceId());
        t.putUUID("routeId", v.routeId());
        t.putDouble("entryAt", v.entryAt());
        t.putString("direction", v.direction().name());
        return t;
    }

    public static CombinedChoice readCombinedChoice(CompoundTag t) {
        return new CombinedChoice(
                uuid(t, "switchSignalId"),
                uuid(t, "branchChoiceId"),
                uuid(t, "sidingChoiceId"),
                uuid(t, "routeId"),
                number(t, "entryAt"),
                Direction.valueOf(string(t, "direction")));
    }

    public static CompoundTag writeRoute(Route v) {
        var t = new CompoundTag();
        t.putUUID("id", v.id());
        t.putInt("number", v.number());
        t.putString("name", v.name());
        t.putDouble("length", v.length());
        t.putString("direction", v.direction().name());
        if (v.startStationId() != null) t.putUUID("startStationId", v.startStationId());
        if (v.endStationId() != null) t.putUUID("endStationId", v.endStationId());
        t.put("mileage", list(v.mileage(), LkjDataCodec::writeMileage));
        t.put("grades", list(v.grades(), LkjDataCodec::writeGrade));
        t.put("limits", list(v.limits(), LkjDataCodec::writeSpeedLimit));
        t.put("signals", list(v.signals(), LkjDataCodec::writeSignal));
        t.put("stations", list(v.stations(), LkjDataCodec::writeStationPoint));
        t.put("boundaries", list(v.boundaries(), LkjDataCodec::writeBoundary));
        t.put("neutralSections", list(v.neutralSections(), LkjDataCodec::writeNeutralSection));
        t.put("curves", list(v.curves(), LkjDataCodec::writeCurve));
        t.put("facilities", list(v.facilities(), LkjDataCodec::writeFacility));
        t.put("corrections", list(v.corrections(), LkjDataCodec::writeCorrection));
        t.put("connections", list(v.connections(), LkjDataCodec::writeConnection));
        t.putUUID("journeyId", v.journeyId());
        t.putString("lineDirection", v.lineDirection().name());
        t.putUUID("lineId", v.lineId());
        t.putString("lineName", v.lineName());
        t.put("tracks", list(v.tracks(), LkjDataCodec::writeTrack));
        t.put("combinations", list(v.combinations(), LkjDataCodec::writeCombinedChoice));
        return t;
    }

    public static Route readRoute(CompoundTag t) {
        return new Route(
                uuid(t, "id"),
                integer(t, "number"),
                string(t, "name"),
                number(t, "length"),
                Direction.valueOf(string(t, "direction")),
                t.contains("startStationId") ? uuid(t, "startStationId") : null,
                t.contains("endStationId") ? uuid(t, "endStationId") : null,
                list(t, "mileage", LkjDataCodec::readMileage),
                list(t, "grades", LkjDataCodec::readGrade),
                list(t, "limits", LkjDataCodec::readSpeedLimit),
                list(t, "signals", LkjDataCodec::readSignal),
                list(t, "stations", LkjDataCodec::readStationPoint),
                list(t, "boundaries", LkjDataCodec::readBoundary),
                list(t, "neutralSections", LkjDataCodec::readNeutralSection),
                list(t, "curves", LkjDataCodec::readCurve),
                list(t, "facilities", LkjDataCodec::readFacility),
                list(t, "corrections", LkjDataCodec::readCorrection),
                list(t, "connections", LkjDataCodec::readConnection),
                uuid(t, "journeyId"),
                LineDirection.valueOf(string(t, "lineDirection")),
                uuid(t, "lineId"),
                string(t, "lineName"),
                list(t, "tracks", LkjDataCodec::readTrack),
                list(t, "combinations", LkjDataCodec::readCombinedChoice));
    }

    private static ListTag drawings(List<LkjSurveyData.Drawing> drawings) {
        return list(drawings, drawing -> SurveyDocumentCodec.encode(drawing.document()));
    }

    private static Map<UUID, LkjSurveyData.Drawing> readDrawings(CompoundTag t, String key) {
        var drawings = new LinkedHashMap<UUID, LkjSurveyData.Drawing>();
        for (var document : list(t, key, SurveyDocumentCodec::decode)) {
            var drawing = new LkjSurveyData.Drawing(document);
            if (drawings.put(drawing.id(), drawing) != null)
                throw new IllegalArgumentException("重复的测绘图 " + document.name());
        }
        return drawings;
    }

    private static CompoundTag writeSurveySnapshot(LkjSurveyData.Snapshot snapshot) {
        var t = new CompoundTag();
        t.putUUID("journey", snapshot.journeyId());
        t.put("drawings", drawings(snapshot.drawings()));
        t.put("paths", list(snapshot.paths(), path -> {
            var row = new CompoundTag();
            row.putUUID("route", path.routeId());
            row.putUUID("option", path.optionId());
            row.put("sections", list(path.sections(), section -> {
                var part = new CompoundTag();
                part.putUUID("sheet", section.drawing().id());
                part.putUUID("visit", section.visitId());
                part.put("legs", list(section.legs(), SurveyDocumentCodec::leg));
                return part;
            }));
            return row;
        }));
        return t;
    }

    private static LkjSurveyData.Snapshot readSurveySnapshot(CompoundTag t) {
        var drawings = readDrawings(t, "drawings");
        var paths = list(t, "paths", row -> new LkjSurveyData.Path(
                uuid(row, "route"), uuid(row, "option"), list(row, "sections", part -> {
                    var drawing = drawings.get(uuid(part, "sheet"));
                    if (drawing == null) throw new IllegalArgumentException("交路副本缺少径路采用的测绘图");
                    return new LkjSurveyData.Section(drawing, uuid(part, "visit"),
                            list(part, "legs", SurveyDocumentCodec::leg));
                })));
        return new LkjSurveyData.Snapshot(uuid(t, "journey"), paths);
    }

    /** Project-only survey data is never included in the three vehicle files. */
    public static CompoundTag writeProject(Project v) {
        return writeProject(v, v.survey());
    }

    /** Ordinary table synchronization never sends the full library and each journey's drawings. */
    public static CompoundTag writeTableView(Project project) {
        return writeProject(project, LkjSurveyData.EMPTY);
    }

    private static CompoundTag writeProject(Project v, LkjSurveyData survey) {
        var t = new CompoundTag();
        RailwayNbt.stamp(t, PROJECT_VERSION);
        t.put("surveyLibrary", drawings(survey.library()));
        t.put("surveySnapshots", list(survey.snapshots(), LkjDataCodec::writeSurveySnapshot));
        t.putUUID("id", v.id());
        t.putString("name", v.name());
        t.putString("outputDirectory", v.outputDirectory());
        t.put("stations", list(v.stations(), LkjDataCodec::writeStation));
        t.put("routes", list(v.routes(), LkjDataCodec::writeRoute));
        t.put("journeys", list(v.journeys(), LkjDataCodec::writeJourney));
        t.put("surveyEdits", list(v.surveyEdits(), edit -> {
            var row = new CompoundTag();
            row.putUUID("route", edit.route());
            row.putString("field", edit.field().name());
            if (edit.from() != null) {
                row.putDouble("from", edit.from());
                row.putDouble("to", edit.to());
            }
            if (edit.recordId() != null) row.putUUID("record", edit.recordId());
            return row;
        }));
        return t;
    }

    /** Read the current editor format, including the drawings adopted by each journey pair. */
    public static Project readProject(CompoundTag t) {
        if (!RailwayNbt.isVersion(t, PROJECT_VERSION))
            throw new IllegalArgumentException(
                    "DMKF2000 工程版本 " + t.get("SchemaVersion") + " 不受支持，请使用 V" + PROJECT_VERSION + " 工程");
        return new Project(
                uuid(t, "id"),
                string(t, "name"),
                string(t, "outputDirectory"),
                list(t, "stations", LkjDataCodec::readStation),
                list(t, "routes", LkjDataCodec::readRoute),
                list(t, "journeys", LkjDataCodec::readJourney),
                list(t, "surveyEdits", row -> new SurveyEdit(
                        uuid(row, "route"), SurveyField.valueOf(string(row, "field")),
                        optionalUuid(row, "record"), row.contains("from") ? number(row, "from") : null,
                        row.contains("to") ? number(row, "to") : null)),
                new LkjSurveyData(List.copyOf(readDrawings(t, "surveyLibrary").values()),
                        list(t, "surveySnapshots", LkjDataCodec::readSurveySnapshot)));
    }

    public static CompoundTag writeFileArea(WorkFiles area) {
        var t = new CompoundTag();
        t.put(
                "files",
                list(
                        area.list(),
                        e -> {
                            var f = new CompoundTag();
                            f.putString("name", e.name());
                            f.putByteArray("bytes", e.bytes());
                            f.putLong("modified", e.modified());
                            return f;
                        }));
        return t;
    }

    public static WorkFiles readFileArea(CompoundTag tag) {
        var area = new WorkFiles();
        if (tag.isEmpty()) return area;
        for (var entry : elements(tag, "files", Tag.TAG_COMPOUND)) {
            var f = (CompoundTag) entry;
            required(f, "bytes", Tag.TAG_BYTE_ARRAY);
            required(f, "modified", Tag.TAG_LONG);
            if (area.read(string(f, "name")).isPresent())
                throw new IllegalArgumentException("文件重复: " + f.getString("name"));
            area.put(
                    new WorkFiles.Entry(
                            string(f, "name"), f.getByteArray("bytes"), f.getLong("modified")));
        }
        return area;
    }

    /** Publish a fresh positioning file even when the project has no surveyed routes. */
    private static byte[] writeGps(Project project, UUID batch) throws IOException {
        var tag = new CompoundTag();
        RailwayNbt.stamp(tag, GPS_VERSION);
        tag.putUUID("batch", batch);
        tag.putString("file", GPS_FILE);
        var paths = new ListTag();
        for (var route : project.routes()) {
            var adopted = project.survey().path(route.id()).orElse(null);
            if (adopted == null) continue;
            var path = LkjGpsData.compile(adopted);
            path.checkLength(route);
            var row = new CompoundTag();
            row.putUUID("route", route.id());
            row.putString("dimension", path.dimension());
            // Four packed doubles per sample keep long curves within the card's NBT budget.
            var values = new long[path.points().size() * 4];
            int i = 0;
            for (var v : path.points()) {
                values[i++] = Double.doubleToLongBits(v.at());
                values[i++] = Double.doubleToLongBits(v.point().x);
                values[i++] = Double.doubleToLongBits(v.point().y);
                values[i++] = Double.doubleToLongBits(v.point().z);
            }
            row.putLongArray("points", values);
            paths.add(row);
        }
        tag.put("paths", paths);
        return compress(tag);
    }

    /** Read only the optional GPS file. Absence is normal. Invalid data never replaces line data. */
    public static Optional<LkjGpsData> loadGps(WorkFiles files, LoadedData lines) throws IOException {
        var file = files.read(GPS_FILE);
        if (file.isEmpty()) return Optional.empty();
        var tag = decompress(file.get().bytes());
        if (!RailwayNbt.isVersion(tag, GPS_VERSION) || !GPS_FILE.equals(string(tag, "file")))
            throw new IllegalArgumentException("定位文件格式或版本不符");
        if (!lines.batchId().equals(uuid(tag, "batch")))
            throw new IllegalArgumentException("定位文件与线路数据混批");
        var paths = new HashMap<UUID, LkjGpsData.Path>();
        for (var entry : elements(tag, "paths", Tag.TAG_COMPOUND)) {
            var row = (CompoundTag) entry;
            var id = uuid(row, "route");
            var route = lines.route(id).orElseThrow(() -> new IllegalArgumentException("定位径路不存在"));
            required(row, "points", Tag.TAG_LONG_ARRAY);
            var values = row.getLongArray("points");
            if (values.length % 4 != 0) throw new IllegalArgumentException("定位点数据不完整");
            var vertices = new ArrayList<Vertex>(values.length / 4);
            for (int i = 0; i < values.length; i += 4) {
                var point = new Vec3(Double.longBitsToDouble(values[i + 1]),
                        Double.longBitsToDouble(values[i + 2]), Double.longBitsToDouble(values[i + 3]));
                vertices.add(new Vertex(point, Double.longBitsToDouble(values[i])));
            }
            var path = new LkjGpsData.Path(string(row, "dimension"), vertices);
            path.checkLength(route);
            if (paths.put(id, path) != null) throw new IllegalArgumentException("定位径路重复");
        }
        return Optional.of(new LkjGpsData(lines.batchId(), paths));
    }

    /** Compile the mandatory line files and an independent GPS file from one adopted snapshot. */
    public static WorkFiles compile(Project project) throws IOException {
        project = LkjCompileScope.prepare(project);
        var issues = LkjValidator.check(project);
        if (issues.stream().anyMatch(i -> i.severity() == Severity.ERROR))
            throw new IllegalArgumentException(issues.toString());
        var batch = UUID.randomUUID();
        var area = new WorkFiles();
        var routes = project.routes();
        var referencedStations = new HashSet<UUID>();
        for (var route : routes) {
            referencedStations.add(route.startStationId());
            referencedStations.add(route.endStationId());
            route.stations().forEach(v -> referencedStations.add(v.stationId()));
            route.boundaries().forEach(v -> referencedStations.add(v.stationId()));
            route.signals().forEach(v -> referencedStations.add(v.stationId()));
            route.tracks().forEach(v -> referencedStations.add(v.stationId()));
        }
        var stations =
                project.stations().stream()
                        .filter(s -> referencedStations.contains(s.id()))
                        .toList();
        for (String name : FILES) {
            var t = new CompoundTag();
            RailwayNbt.stamp(t, LINE_VERSION);
            t.putUUID("batch", batch);
            t.putString("file", name);
            if (name.equals("2KDATA.ZMB")) t.put("stations", list(stations, LkjDataCodec::writeStation));
            if (name.equals("2KDATA.XLB") || name.equals("2KDATA.DAT"))
                t.put("journeys", list(project.journeys(), LkjDataCodec::writeJourney));
            if (name.equals("2KDATA.DAT")) t.put("routes", list(routes, LkjDataCodec::writeRoute));
            area.put(name, compress(t));
        }
        area.put(GPS_FILE, writeGps(project, batch));
        return area;
    }

    /** Read the three mandatory line files, regardless of the presence or condition of GPS data. */
    public static LoadResult load(WorkFiles files) {
        try {
            var tags = new ArrayList<CompoundTag>();
            UUID batch = null;
            for (String name : FILES) {
                var entry =
                        files.read(name)
                                .orElseThrow(() -> new IllegalArgumentException("缺少文件: " + name));
                var tag = decompress(entry.bytes());
                if (!RailwayNbt.isVersion(tag, LINE_VERSION))
                    throw new IllegalArgumentException("线路文件版本不支持: " + name);
                if (!name.equals(string(tag, "file")))
                    throw new IllegalArgumentException("文件类型不一致: " + name);
                var next = uuid(tag, "batch");
                if (batch != null && !batch.equals(next))
                    throw new IllegalArgumentException("线路文件混批");
                batch = next;
                tags.add(tag);
            }
            var stations = list(tags.get(0), "stations", LkjDataCodec::readStation);
            var routes = list(tags.get(2), "routes", LkjDataCodec::readRoute);
            var journeys = list(tags.get(1), "journeys", LkjDataCodec::readJourney);
            if (!journeys.equals(list(tags.get(2), "journeys", LkjDataCodec::readJourney)))
                throw new IllegalArgumentException("交路入口索引不一致");
            var issues =
                    LkjValidator.check(
                            new Project(
                                    UUID.randomUUID(),
                                    "loaded",
                                    "output",
                                    stations,
                                    routes,
                                    journeys));
            if (issues.stream().anyMatch(i -> i.severity() == Severity.ERROR))
                return new LoadResult(null, issues);
            return new LoadResult(new LoadedData(batch, stations, routes, journeys), issues);
        } catch (IOException | RuntimeException e) {
            return new LoadResult(
                    null,
                    List.of(
                            new Issue(
                                    Severity.ERROR,
                                    "文件",
                                    Objects.toString(e.getMessage(), "无法解析"))));
        }
    }
}
