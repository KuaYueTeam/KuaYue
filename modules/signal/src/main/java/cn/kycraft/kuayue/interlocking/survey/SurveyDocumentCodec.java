package cn.kycraft.kuayue.interlocking.survey;

import cn.kycraft.kuayue.storage.RailwayNbt;
import static cn.kycraft.kuayue.interlocking.survey.SurveyDocument.*;
import static cn.kycraft.kuayue.interlocking.survey.SurveyRails.*;

import cn.kycraft.kuayue.interlocking.signal.SignalConfigurationCodec;

import com.simibubi.create.content.trains.graph.DimensionPalette;
import com.simibubi.create.content.trains.graph.TrackNodeLocation;

import net.minecraft.core.BlockPos;
import net.minecraft.nbt.*;
import net.minecraft.world.phys.Vec3;

import java.util.*;
import java.io.*;
import java.util.function.Function;

/** The sole NBT schema for drawings, geometry, field context and stock previews. */
public final class SurveyDocumentCodec {
    public static final int VERSION = 5;

    private SurveyDocumentCodec() {}

    static byte[] encodeScan(List<SurveyDocument> sheets, SurveyDocument atlas) throws IOException {
        var root = new CompoundTag();
        var pages = new ListTag();
        for (var sheet : sheets) pages.add(SurveyDocumentCodec.encode(sheet));
        root.put("Sheets", pages);
        if (atlas != null) root.put("Atlas", SurveyDocumentCodec.encode(atlas));
        var bytes = new ByteArrayOutputStream();
        NbtIo.writeCompressed(root, bytes);
        return bytes.toByteArray();
    }

    static SurveyScan.Scan decodeScan(byte[] data) throws IOException {
        var root = NbtIo.readCompressed(new ByteArrayInputStream(data), NbtAccounter.create(256L << 20));
        var list = root.getList("Sheets", Tag.TAG_COMPOUND);
        boolean atlas = root.contains("Atlas", Tag.TAG_COMPOUND);
        if (list.isEmpty() || list.size() > (atlas ? AtlasPages.SIZE * AtlasPages.LIMIT : 1))
            throw new IOException("扫描件无效");
        return new SurveyScan.Scan(list.stream().map(t -> SurveyDocumentCodec.decode((CompoundTag)t)).toList(),
                atlas ? SurveyDocumentCodec.decode(root.getCompound("Atlas")) : null);
    }

    private static UUID uuid(CompoundTag t, String key) {
        return t.hasUUID(key) ? t.getUUID(key) : null;
    }

    private static void uuid(CompoundTag t, String key, UUID id) {
        if (id != null) t.putUUID(key, id);
    }

    private static <T> ListTag list(Collection<T> values, Function<T, ? extends Tag> encode) {
        var out = new ListTag();
        values.forEach(v -> out.add(encode.apply(v)));
        return out;
    }

    private static <T> List<T> list(CompoundTag t, String key, Function<CompoundTag, T> decode) {
        return t.getList(key, Tag.TAG_COMPOUND).stream()
                .map(CompoundTag.class::cast)
                .map(decode)
                .toList();
    }

    private static ListTag vector(Vec3 v) {
        var t = new ListTag();
        t.add(DoubleTag.valueOf(v.x));
        t.add(DoubleTag.valueOf(v.y));
        t.add(DoubleTag.valueOf(v.z));
        return t;
    }

    private static Vec3 vector(ListTag t) {
        return new Vec3(t.getDouble(0), t.getDouble(1), t.getDouble(2));
    }

    static CompoundTag point(Point p) {
        var t = new CompoundTag();
        t.putString("Edge", p.edge());
        t.putDouble("At", p.at());
        t.put("XYZ", vector(p.xyz()));
        if (!p.address().isEmpty()) t.putString("Address", p.address());
        return t;
    }

    static Point point(CompoundTag t) {
        return new Point(
                t.getString("Edge"),
                t.getDouble("At"),
                vector(t.getList("XYZ", Tag.TAG_DOUBLE)),
                t.getString("Address"));
    }

    /** Encode a directed rail segment for a stored survey path. */
    public static CompoundTag leg(Leg l) {
        var t = new CompoundTag();
        t.putString("Edge", l.edge());
        t.putDouble("From", l.from());
        t.putDouble("To", l.to());
        return t;
    }

    /** Read a directed rail segment in drawing coordinates. */
    public static Leg leg(CompoundTag t) {
        return new Leg(t.getString("Edge"), t.getDouble("From"), t.getDouble("To"));
    }

    static CompoundTag reference(RailRef ref) {
        var palette = new DimensionPalette();
        var t = new CompoundTag();
        t.put("From", ref.from().write(palette));
        t.put("To", ref.to().write(palette));
        t.putDouble("Metres", ref.metres());
        t.putBoolean("Straight", ref.straight());
        if (!ref.straight()) t.putString("CurveShape", ref.curveShape());
        palette.write(t);
        return t;
    }

    static RailRef reference(CompoundTag t) {
        var p = DimensionPalette.read(t);
        return new RailRef(
                TrackNodeLocation.read(t.getCompound("From"), p),
                TrackNodeLocation.read(t.getCompound("To"), p),
                t.getDouble("Metres"),
                t.getBoolean("Straight"),
                t.getString("CurveShape"));
    }

    static CompoundTag rail(Rail r) {
        var t = new CompoundTag();
        t.putString("E", r.edge());
        t.putString("A", r.a());
        t.putString("B", r.b());
        t.putDouble("L", r.lo());
        t.putDouble("H", r.hi());
        t.put("S", list(r.shape(), SurveyDocumentCodec::vector));
        if (r.source() != null) t.put("Source", reference(r.source()));
        return t;
    }

    static Rail rail(CompoundTag t) {
        return new Rail(
                t.getString("E"),
                t.getString("A"),
                t.getString("B"),
                t.getDouble("L"),
                t.getDouble("H"),
                t.getList("S", Tag.TAG_LIST).stream().map(x -> vector((ListTag) x)).toList(),
                t.contains("Source") ? reference(t.getCompound("Source")) : null);
    }

    public static CompoundTag terminal(Terminal x) {
        var t = new CompoundTag();
        t.putUUID("Id", x.id());
        t.putUUID("Gate", x.gate());
        if (x.head() != null) t.put("Head", axleCounter(x.head()));
        t.putBoolean("IntoPositive", x.intoPositive());
        if (!x.directionName().isEmpty()) t.putString("DirectionName", x.directionName());
        return t;
    }

    public static Terminal terminal(CompoundTag t) {
        return new Terminal(
                t.getUUID("Id"),
                t.getUUID("Gate"),
                t.contains("Head") ? axleCounter(t.getCompound("Head")) : null,
                t.getBoolean("IntoPositive"), t.getString("DirectionName"));
    }

    static CompoundTag gate(Gate g) {
        var t = point(g.point());
        if (g.terminal() != null) t.put("Terminal", terminal(g.terminal()));
        t.putString("Kind", g.kind().name());
        t.putBoolean("Forward", g.forward());
        t.putUUID("Id", g.id());
        t.putString("Number", g.number());
        if (g.configuration() != null)
            t.put("Installation", SignalConfigurationCodec.write(g.configuration()));
        return t;
    }

    static Gate gate(CompoundTag t) {
        var original =
                new Gate(
                        point(t), t.getBoolean("Forward"), SignalKind.valueOf(t.getString("Kind")));
        return new Gate(
                original.point(),
                original.forward(),
                original.kind(),
                t.hasUUID("Id") ? t.getUUID("Id") : original.id(),
                t.getString("Number"),
                t.contains("Installation")
                        ? SignalConfigurationCodec.read(t.getCompound("Installation"))
                        : null,
                t.contains("Terminal") ? terminal(t.getCompound("Terminal")) : null);
    }

    public static CompoundTag rails(SurveyRails map) {
        var t = new CompoundTag();
        t.put("Rails", list(map.rails, SurveyDocumentCodec::rail));
        t.put("Gates", list(map.gates, SurveyDocumentCodec::gate));
        if (!map.divisions.isEmpty()) t.put("Divisions", list(map.divisions, SurveyDocumentCodec::point));
        t.put("Insulators", list(map.insulators, SurveyDocumentCodec::insulator));
        if (!map.axleCounters.isEmpty())
            t.put("AxleCounters", list(map.axleCounters, SurveyDocumentCodec::axleCounter));
        if (!map.forks.isEmpty())
            t.put(
                    "Forks",
                    list(
                            new TreeMap<>(map.forks).values(),
                            f -> {
                                var n = new CompoundTag();
                                n.putString("Vertex", f.vertex());
                                n.putInt("Normal", f.normal());
                                n.putInt("Fitted", f.fitted());
                                n.put("Exits", list(f.exits(), StringTag::valueOf));
                                return n;
                            }));
        t.put("Turns", list(new TreeSet<>(map.turns), StringTag::valueOf));
        return t;
    }

    public static SurveyRails rails(CompoundTag t) {
        var turns = new HashSet<String>();
        for (var x : t.getList("Turns", Tag.TAG_STRING)) turns.add(x.getAsString());
        var forks = new TreeMap<String, SurveyRails.MeasuredFork>();
        for (var n : list(t, "Forks", Function.identity())) {
            String key = n.getString("Vertex");
            forks.put(
                    key,
                    new SurveyRails.MeasuredFork(
                            key,
                            n.getList("Exits", Tag.TAG_STRING).stream()
                                    .map(Tag::getAsString)
                                    .toList(),
                            n.getInt("Normal"),
                            n.getInt("Fitted")));
        }
        return new SurveyRails(
                list(t, "Rails", SurveyDocumentCodec::rail),
                list(t, "Gates", SurveyDocumentCodec::gate),
                list(t, "Insulators", SurveyDocumentCodec::insulator),
                turns,
                forks,
                list(t, "Divisions", SurveyDocumentCodec::point),
                list(t, "AxleCounters", SurveyDocumentCodec::axleCounter));
    }

    private static CompoundTag insulator(Insulator joint) {
        var t = point(joint.point());
        t.putUUID("Id", joint.id());
        return t;
    }

    private static Insulator insulator(CompoundTag t) {
        return new Insulator(point(t), t.getUUID("Id"));
    }

    private static CompoundTag axleCounter(AxlePoint axle) {
        var t = point(axle.point());
        t.putBoolean("Forward", axle.forward());
        t.putUUID("Id", axle.id());
        return t;
    }

    private static AxlePoint axleCounter(CompoundTag t) {
        return new AxlePoint(point(t), t.getBoolean("Forward"), t.getUUID("Id"));
    }

    private static CompoundTag located(Located p) {
        var t = p.point == null ? new CompoundTag() : point(p.point);
        uuid(t, "Id", p.id);
        if (!p.name.isEmpty()) t.putString("Name", p.name);
        if (p.tangent != null) t.put("Tangent", vector(p.tangent));
        if (p.pending) t.putBoolean("Pending", true);
        return t;
    }

    private static <T extends Located> T located(CompoundTag t, T p) {
        p.id = uuid(t, "Id");
        p.name = t.getString("Name");
        p.point = t.contains("Edge") ? point(t) : null;
        p.tangent = t.contains("Tangent") ? vector(t.getList("Tangent", Tag.TAG_DOUBLE)) : null;
        p.pending = t.getBoolean("Pending");
        return p;
    }

    private static CompoundTag waypoint(Waypoint p) {
        var t = located(p);
        uuid(t, "Track", p.stock);
        if (p.reverse) t.putBoolean("Reverse", true);
        return t;
    }

    private static Waypoint waypoint(CompoundTag t) {
        var p = located(t, new Waypoint());
        p.stock = uuid(t, "Track");
        p.reverse = t.getBoolean("Reverse");
        return p;
    }

    private static CompoundTag stock(Stock s) {
        var t = located(s);
        t.put("Pins", list(s.pins, SurveyDocumentCodec::point));
        t.put("Path", list(s.path, SurveyDocumentCodec::leg));
        t.putBoolean("AlongTangent", s.alongTangent);
        return t;
    }

    private static Stock stock(CompoundTag t) {
        var s = located(t, new Stock());
        s.pins = list(t, "Pins", SurveyDocumentCodec::point);
        s.path = list(t, "Path", SurveyDocumentCodec::leg);
        s.alongTangent = t.getBoolean("AlongTangent");
        return s;
    }

    private static CompoundTag mileage(MileageMark p) {
        var t = located(p);
        t.putLong("Km", p.millimetres);
        return t;
    }

    private static MileageMark mileage(CompoundTag t) {
        var p = located(t, new MileageMark());
        p.millimetres = t.getLong("Km");
        return p;
    }

    private static CompoundTag source(MileageSource p) {
        var t = located(p);
        uuid(t, "Visit", p.visit);
        return t;
    }

    private static MileageSource source(CompoundTag t) {
        var p = located(t, new MileageSource());
        p.visit = uuid(t, "Visit");
        return p;
    }

    private static CompoundTag borrowed(MileageReference p) {
        var t = located(p);
        if (p.source != null) t.put("Source", source(p.source));
        return t;
    }

    private static MileageReference borrowed(CompoundTag t) {
        var p = located(t, new MileageReference());
        p.source = t.contains("Source") ? source(t.getCompound("Source")) : null;
        return p;
    }

    private static CompoundTag declaration(Declaration d) {
        var t = new CompoundTag();
        uuid(t, "Id", d.id);
        uuid(t, "Station", d.station);
        t.putInt("RemotePass", d.remotePass);
        if (d.local != null) t.put("Local", located(d.local));
        if (d.remote != null) t.put("Remote", located(d.remote));
        return t;
    }

    private static Declaration declaration(CompoundTag t) {
        var d = new Declaration();
        d.id = uuid(t, "Id");
        d.station = uuid(t, "Station");
        d.remotePass = t.getInt("RemotePass");
        d.local = t.contains("Local") ? located(t.getCompound("Local"), new Located()) : null;
        d.remote = t.contains("Remote") ? located(t.getCompound("Remote"), new Located()) : null;
        return d;
    }

    private static CompoundTag choices(RouteChoices c) {
        var t = new CompoundTag();
        if (c.start != null) t.put("Start", waypoint(c.start));
        if (c.end != null) t.put("End", waypoint(c.end));
        t.put("Via", list(c.via, SurveyDocumentCodec::waypoint));
        return t;
    }

    private static <T extends RouteChoices> T choices(CompoundTag t, T c) {
        c.start = t.contains("Start") ? waypoint(t.getCompound("Start")) : null;
        c.end = t.contains("End") ? waypoint(t.getCompound("End")) : null;
        c.via.addAll(list(t, "Via", SurveyDocumentCodec::waypoint));
        return c;
    }

    private static CompoundTag section(RouteSection s) {
        var t = new CompoundTag();
        var a = point(s.start());
        var b = point(s.end());
        if (s.pending()) {
            a.putBoolean("Pending", true);
            b.putBoolean("Pending", true);
        }
        t.put("Start", a);
        t.put("End", b);
        return t;
    }

    private static RouteSection section(CompoundTag t) {
        var a = t.getCompound("Start");
        var b = t.getCompound("End");
        return new RouteSection(
                point(a), point(b), a.getBoolean("Pending") || b.getBoolean("Pending"));
    }

    static CompoundTag route(Route r) {
        var t = new CompoundTag();
        uuid(t, "Id", r.id);
        uuid(t, "Line", r.service.line());
        t.putString("Direction", r.service.direction().name());
        t.putInt("Pass", r.service.pass());
        if (r.adopted != null) {
            t.merge(choices(r.adopted));
            t.put("Path", list(r.adopted.path, SurveyDocumentCodec::leg));
            if (r.adopted.pending) t.putBoolean("Pending", true);
        }
        if (r.draft != null) {
            t.put("Working", choices(r.draft));
            if (!r.draft.preview.isEmpty())
                t.put("Preview", list(r.draft.preview, SurveyDocumentCodec::leg));
        }
        if (r.section != null) t.put("Section", section(r.section));
        t.put("Mileage", list(r.mileage, SurveyDocumentCodec::mileage));
        t.put("Centres", list(r.centres, SurveyDocumentCodec::located));
        t.put("Refs", list(r.references, SurveyDocumentCodec::borrowed));
        t.put("Declarations", list(r.declarations, SurveyDocumentCodec::declaration));
        return t;
    }

    static Route route(CompoundTag t) {
        var r =
                new Route(
                        new RouteService(
                                t.getUUID("Line"),
                                RouteService.Direction.valueOf(t.getString("Direction")),
                                t.getInt("Pass")));
        r.id = t.getUUID("Id");
        if (t.contains("Path")) {
            r.adopted = choices(t, new RoutePlan());
            r.adopted.path = list(t, "Path", SurveyDocumentCodec::leg);
            r.adopted.pending = t.getBoolean("Pending");
        }
        if (t.contains("Working")) {
            r.draft = choices(t.getCompound("Working"), new RouteDraft());
            r.draft.preview = list(t, "Preview", SurveyDocumentCodec::leg);
        }
        if (t.contains("Section")) r.section = section(t.getCompound("Section"));
        r.mileage.addAll(list(t, "Mileage", SurveyDocumentCodec::mileage));
        r.centres.addAll(list(t, "Centres", x -> located(x, new Located())));
        r.references.addAll(list(t, "Refs", SurveyDocumentCodec::borrowed));
        r.declarations.addAll(list(t, "Declarations", SurveyDocumentCodec::declaration));
        return r;
    }

    public static CompoundTag encode(SurveyDocument d) {
        var t = new CompoundTag();
        RailwayNbt.stamp(t, VERSION);
        uuid(t, "SheetId", d.id);
        uuid(t, "StationId", d.station);
        if (!d.name.isEmpty()) t.putString("Name", d.name);
        if (!d.stationCode.isEmpty()) t.putString("StationCode", d.stationCode);
        if (!d.dimension.isEmpty()) t.putString("Dimension", d.dimension);
        if (d.map != null) t.put("Map", rails(d.map));
        if (d.seed != null) t.put("Seed", point(d.seed));
        if (d.sealed) t.putBoolean("Sealed", true);
        if (!d.extensions.isEmpty()) t.put("Extensions", list(d.extensions, SurveyDocumentCodec::point));
        var s = d.selection;
        uuid(t, "ActiveLine", s.line);
        uuid(t, "ActiveVisit", s.route);
        uuid(t, "Filter", s.filter);
        if (s.mode != StationSheet.Mode.SURVEY) t.putString("Mode", s.mode.name());
        if (s.direction != RouteService.Direction.DOWN)
            t.putString("Direction", s.direction.name());
        if (s.pass != 0) t.putInt("Pass", s.pass);
        if (s.page != 0) t.putInt("Page", s.page);
        if (s.pageCount != 0) t.putInt("PageCount", s.pageCount);
        if (!d.lines.isEmpty())
            t.put(
                    "Lines",
                    list(
                            d.lines,
                            l -> {
                                var x = new CompoundTag();
                                x.putUUID("Id", l.id());
                                x.putString("Name", l.name());
                                uuid(x, "ApprovalId", l.approvalId());
                                if (!l.approvalName().isEmpty())
                                    x.putString("ApprovalName", l.approvalName());
                                return x;
                            }));
        if (!d.stocks.isEmpty()) t.put("Tracks", list(d.stocks, SurveyDocumentCodec::stock));
        if (!d.routes.isEmpty()) t.put("Visits", list(d.routes, SurveyDocumentCodec::route));
        if (d.base != null) t.put("BasePick", source(d.base));
        return t;
    }

    public static SurveyDocument decode(CompoundTag t) {
        if (!t.contains("SchemaVersion") && t.contains("Version"))
            throw new IllegalArgumentException("旧版测绘图使用 Version 字段，请重新测绘");
        if (!RailwayNbt.isVersion(t, VERSION))
            throw new IllegalArgumentException(
                    "Unsupported survey document version " + t.get("SchemaVersion"));
        var d = new SurveyDocument();
        d.id = uuid(t, "SheetId");
        d.station = uuid(t, "StationId");
        d.name = t.getString("Name");
        d.stationCode = t.getString("StationCode");
        d.dimension = t.getString("Dimension");
        d.map = t.contains("Map") ? rails(t.getCompound("Map")) : null;
        d.seed = t.contains("Seed") ? point(t.getCompound("Seed")) : null;
        d.extensions.addAll(list(t, "Extensions", SurveyDocumentCodec::point));
        d.sealed = t.getBoolean("Sealed");
        var s = d.selection;
        s.line = uuid(t, "ActiveLine");
        s.route = uuid(t, "ActiveVisit");
        s.filter = uuid(t, "Filter");
        s.mode =
                t.contains("Mode")
                        ? StationSheet.Mode.valueOf(t.getString("Mode"))
                        : StationSheet.Mode.SURVEY;
        s.direction =
                t.contains("Direction")
                        ? RouteService.Direction.valueOf(t.getString("Direction"))
                        : RouteService.Direction.DOWN;
        s.pass = t.getInt("Pass");
        s.page = t.getInt("Page");
        s.pageCount = t.getInt("PageCount");
        d.lines.addAll(
                list(
                        t,
                        "Lines",
                        x ->
                                new Line(
                                        x.getUUID("Id"),
                                        x.getString("Name"),
                                        uuid(x, "ApprovalId"),
                                        x.getString("ApprovalName"))));
        d.stocks.addAll(list(t, "Tracks", SurveyDocumentCodec::stock));
        d.routes.addAll(list(t, "Visits", SurveyDocumentCodec::route));
        d.base = t.contains("BasePick") ? source(t.getCompound("BasePick")) : null;
        return d;
    }

    static CompoundTag field(FieldTarget f) {
        var t = reference(f.reference());
        t.merge(point(f.point()));
        if (f.mast() != null) t.putLong("Mast", f.mast().asLong());
        if (f.kind() != null) t.putString("Kind", f.kind());
        t.putString("Mode", f.mode().name());
        return t;
    }

    static FieldTarget field(CompoundTag t) {
        return new FieldTarget(
                reference(t),
                point(t),
                t.contains("Mast") ? BlockPos.of(t.getLong("Mast")) : null,
                t.contains("Kind") ? t.getString("Kind") : null,
                StationSheet.Mode.valueOf(t.getString("Mode")));
    }

    static CompoundTag preview(StockPreview v) {
        var t = new CompoundTag();
        t.putString("Dimension", v.dimension());
        t.put("Map", rails(v.map()));
        t.put("Path", list(v.path(), SurveyDocumentCodec::leg));
        t.putBoolean("OneWay", v.oneWay());
        if (v.base() != null) t.put("Base", list(v.base(), SurveyDocumentCodec::leg));
        if (v.turnout() != null) t.put("Turnout", point(v.turnout()));
        t.putString("ActiveRole", v.activeRole().name());
        t.put(
                "Paths",
                list(
                        v.paths(),
                        path -> {
                            var item = new CompoundTag();
                            item.putUUID("Id", path.id());
                            item.putString("Label", path.label());
                            item.putString("Role", path.role().name());
                            item.put("Legs", list(path.legs(), SurveyDocumentCodec::leg));
                            return item;
                        }));
        t.put(
                "Markers",
                list(
                        v.markers(),
                        marker -> {
                            var item = new CompoundTag();
                            item.putUUID("Id", marker.id());
                            item.putString("Kind", marker.kind().name());
                            item.putString("Label", marker.label());
                            item.putString("Role", marker.role().name());
                            item.put("Anchor", point(marker.anchor()));
                            item.put("Tangent", vector(marker.tangent()));
                            return item;
                        }));
        return t;
    }

    static StockPreview preview(CompoundTag t) {
        return new StockPreview(
                t.getString("Dimension"),
                rails(t.getCompound("Map")),
                list(t, "Path", SurveyDocumentCodec::leg),
                t.getBoolean("OneWay"),
                t.contains("Base") ? list(t, "Base", SurveyDocumentCodec::leg) : null,
                t.contains("Turnout") ? point(t.getCompound("Turnout")) : null,
                list(
                        t,
                        "Paths",
                        item ->
                                new StockPreview.Path(
                                        item.getUUID("Id"),
                                        item.getString("Label"),
                                        StockPreview.Role.valueOf(item.getString("Role")),
                                        list(item, "Legs", SurveyDocumentCodec::leg))),
                list(
                        t,
                        "Markers",
                        item ->
                                new StockPreview.Marker(
                                        item.getUUID("Id"),
                                        StockPreview.MarkerKind.valueOf(item.getString("Kind")),
                                        point(item.getCompound("Anchor")),
                                        vector(item.getList("Tangent", Tag.TAG_DOUBLE)),
                                        item.getString("Label"),
                                        StockPreview.Role.valueOf(item.getString("Role")))),
                StockPreview.Role.valueOf(t.getString("ActiveRole")));
    }
}
