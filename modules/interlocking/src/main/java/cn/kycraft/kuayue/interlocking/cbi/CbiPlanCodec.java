package cn.kycraft.kuayue.interlocking.cbi;

import cn.kycraft.kuayue.storage.RailwayNbt;
import cn.kycraft.kuayue.interlocking.cbi.CbiConditionHooks.HookSlot;
import cn.kycraft.kuayue.interlocking.cbi.CbiConditionHooks.RouteHooks;
import cn.kycraft.kuayue.interlocking.cbi.CbiInterlockingTable.BlockGateEntry;
import cn.kycraft.kuayue.interlocking.cbi.CbiInterlockingTable.DeviceTable;
import cn.kycraft.kuayue.interlocking.cbi.CbiInterlockingTable.PointEntry;
import cn.kycraft.kuayue.interlocking.cbi.CbiInterlockingTable.RouteEntry;
import cn.kycraft.kuayue.interlocking.cbi.CbiInterlockingTable.SectionEntry;
import cn.kycraft.kuayue.interlocking.cbi.CbiInterlockingTable.SignalEntry;
import cn.kycraft.kuayue.interlocking.cbi.CbiInterlockingTable.ZoneEntry;
import cn.kycraft.kuayue.interlocking.design.ChannelKey;
import cn.kycraft.kuayue.interlocking.design.LogicGraph;
import cn.kycraft.kuayue.interlocking.design.LogicGraph.Conflict;
import cn.kycraft.kuayue.interlocking.design.LogicGraph.Node;
import cn.kycraft.kuayue.interlocking.design.LogicGraph.Op;
import cn.kycraft.kuayue.interlocking.design.LogicGraph.Rule;
import cn.kycraft.kuayue.interlocking.design.StandardPorts.SignalPort;
import cn.kycraft.kuayue.interlocking.design.StandardPorts.StandardPortId;
import cn.kycraft.kuayue.interlocking.design.StationClearance;
import cn.kycraft.kuayue.interlocking.design.StationDesign;
import cn.kycraft.kuayue.interlocking.plan.InterlockingPlan;
import cn.kycraft.kuayue.interlocking.plan.InterlockingPlan.JointEnd;
import cn.kycraft.kuayue.interlocking.plan.InterlockingPlan.Kind;
import cn.kycraft.kuayue.interlocking.signal.SignalConfigurationCodec;
import cn.kycraft.kuayue.interlocking.survey.SurveyDocumentCodec;
import cn.kycraft.kuayue.interlocking.survey.SurveyRails;
import cn.kycraft.kuayue.interlocking.survey.SurveyRails.SignalKind;
import cn.kycraft.kuayue.storage.WorkVolume;

import net.minecraft.nbt.*;
import net.minecraft.world.phys.Vec3;

import java.io.*;
import java.util.*;

/**
 * Versioned binary NBT codec for {@link CbiPlan} files in a {@link WorkVolume}.
 * The file picker supports any directory. Name-based exports default to {@code cbi_plans/}.
 * All imports enforce the same integrity checks.
 */
public final class CbiPlanCodec {
    /**
     * V3 introduced compiled fouling-joint checks. V4 uses the integer SchemaVersion key
     * and requires a Clearance list on every route, including an empty list when applicable.
     * Each check records Track, Isolator and the required Normal position.
     */
    public static final int VERSION = 4;
    public static final String PLANS_DIR = "cbi_plans";
    public static final String FILE_EXTENSION = ".cbi_plan";
    private static final int MAX_BYTES = 32 << 20;

    private CbiPlanCodec() {}

    /** Build the default export path from a plain plan name, optionally with its extension. */
    public static String pathFor(String name) {
        if (name == null) {
            throw new IllegalArgumentException("无效的 CBI 计划文件名: null");
        }
        String base =
                name.endsWith(FILE_EXTENSION)
                        ? name.substring(0, name.length() - FILE_EXTENSION.length())
                        : name;
        if (base.isBlank()
                || base.length() > 55
                || !base.matches("[\\p{L}\\p{N}_（）() ·-]+")
                || !base.equals(base.strip())) {
            throw new IllegalArgumentException("无效的 CBI 计划文件名: " + name);
        }
        return PLANS_DIR + "/" + base + FILE_EXTENSION;
    }

    public static String writeToVolume(WorkVolume volume, String name, CbiPlan plan)
            throws IOException {
        Objects.requireNonNull(volume, "volume");
        Objects.requireNonNull(plan, "plan");
        String path = pathFor(name);
        byte[] bytes = encodeBytes(plan);
        volume.write(path, bytes);
        return path;
    }

    public static CbiPlan readFromVolume(WorkVolume volume, String path) throws IOException {
        Objects.requireNonNull(volume, "volume");
        Objects.requireNonNull(path, "path");
        byte[] bytes = volume.read(path);
        return decodeBytes(bytes);
    }

    /** List all .cbi_plan paths on the volume, sorted by full path across user-selected folders. */
    public static List<String> listInVolume(WorkVolume volume) throws IOException {
        Objects.requireNonNull(volume, "volume");
        return volume.paths().stream().filter(path -> path.endsWith(FILE_EXTENSION)).sorted().toList();
    }

    public static byte[] encodeBytes(CbiPlan plan) {
        var root = encodeTag(plan);
        try {
            var baos = new ByteArrayOutputStream(8192);
            NbtIo.writeCompressed(root, baos);
            byte[] bytes = baos.toByteArray();
            if (bytes.length > MAX_BYTES) {
                throw new IllegalArgumentException("CBI 计划体积超限: " + bytes.length);
            }
            return bytes;
        } catch (IOException e) {
            throw new UncheckedIOException("Failed to encode CbiPlan NBT", e);
        }
    }

    public static CbiPlan decodeBytes(byte[] bytes) {
        if (bytes == null || bytes.length == 0 || bytes.length > MAX_BYTES) {
            throw new IllegalArgumentException("CBI 计划文件大小无效");
        }
        try {
            var root =
                    NbtIo.readCompressed(
                            new ByteArrayInputStream(bytes), NbtAccounter.create(64L << 20));
            return decodeTag(root);
        } catch (IOException e) {
            throw new IllegalArgumentException("无法读取 CBI 计划二进制 NBT: " + e.getMessage(), e);
        }
    }

    public static CompoundTag encodeTag(CbiPlan plan) {
        Objects.requireNonNull(plan, "plan");
        var errors = plan.validate();
        if (!errors.isEmpty()) {
            throw new IllegalArgumentException("拒绝编码无效的 CBI 计划: " + String.join("; ", errors));
        }
        var root = new CompoundTag();
        RailwayNbt.stamp(root, plan.version());
        root.putString("StationName", plan.stationName());
        root.putString("Dimension", plan.dimension());
        root.put("ManagedAreas", encodeStringList(plan.managedAreas()));
        root.put("Table", encodeTable(plan.table()));
        root.put("Hooks", encodeHooks(plan.hooks()));
        root.put("FieldSites", encodeSites(plan.fieldSites()));
        root.put("ExternalPorts", encodeChannels(plan.externalPorts()));
        return root;
    }

    public static CbiPlan decodeTag(CompoundTag root) {
        Objects.requireNonNull(root, "root");
        if (!RailwayNbt.isVersion(root, VERSION)) {
            throw new IllegalArgumentException("不支持的 CBI 计划版本 " + root.get("SchemaVersion"));
        }
        if (!root.contains("StationName", Tag.TAG_STRING)
                || !root.contains("Dimension", Tag.TAG_STRING)
                || !root.contains("Table", Tag.TAG_COMPOUND)) {
            throw new IllegalArgumentException("CBI 计划缺少必需字段");
        }
        String stationName = root.getString("StationName");
        String dimension = root.getString("Dimension");
        var managedAreas = new LinkedHashSet<>(decodeStringList(root.getList("ManagedAreas", Tag.TAG_STRING)));
        var table = decodeTable(root.getCompound("Table"));
        var hooks =
                root.contains("Hooks", Tag.TAG_COMPOUND)
                        ? decodeHooks(root.getCompound("Hooks"))
                        : CbiConditionHooks.EMPTY;
        var sites =
                root.contains("FieldSites", Tag.TAG_LIST)
                        ? decodeSites(root.getList("FieldSites", Tag.TAG_COMPOUND))
                        : Map.<String, CbiPlan.Site>of();
        var externalPorts =
                root.contains("ExternalPorts", Tag.TAG_LIST)
                        ? decodeChannels(root.getList("ExternalPorts", Tag.TAG_COMPOUND))
                        : List.<ChannelKey>of();
        var plan =
                new CbiPlan(
                        VERSION, stationName, dimension, managedAreas, table, hooks, sites, externalPorts);
        var errors = plan.validate();
        if (!errors.isEmpty()) {
            throw new IllegalArgumentException("CBI 计划完整性校验失败: " + String.join("; ", errors));
        }
        return plan;
    }

    private static CompoundTag encodeTable(CbiInterlockingTable table) {
        var tag = new CompoundTag();
        tag.put("ManagedAreas", encodeStringList(table.managedAreas()));

        var sigs = new ListTag();
        for (var s : table.signals().values()) {
            var t = new CompoundTag();
            t.putString("Area", s.area());
            t.putString("Id", s.signalId());
            t.putString("Name", s.name());
            t.putString("Kind", s.kind().name());
            t.put("Lamps", encodeStringList(s.lamps()));
            t.putBoolean("Entry", s.entryGate());
            t.putBoolean("IndicationOnly", s.indicationOnly());
            if (s.terminalId() != null) t.putUUID("Terminal", s.terminalId());
            if (!s.blockGateId().isEmpty()) t.putString("BlockGate", s.blockGateId());
            sigs.add(t);
        }
        tag.put("Signals", sigs);

        var pts = new ListTag();
        for (var p : table.points().values()) {
            var t = new CompoundTag();
            t.putString("Area", p.area());
            t.putString("Id", p.forkId());
            t.putString("Name", p.name());
            t.put("Group", encodeStringList(p.groupForks()));
            t.putBoolean("Inverted", p.inverted());
            t.put("ProtectedSections", encodeStringList(p.protectedSections()));
            pts.add(t);
        }
        tag.put("Points", pts);

        var secs = new ListTag();
        for (var s : table.sections().values()) {
            var t = new CompoundTag();
            t.putString("Area", s.area());
            t.putString("Id", s.sectionId());
            t.putString("Name", s.name());
            t.put("Tracks", encodeStringList(s.trackIds()));
            secs.add(t);
        }
        tag.put("Sections", secs);

        var zones = new ListTag();
        for (var z : table.zones()) {
            var t = new CompoundTag();
            t.putString("Area", z.area());
            t.put("Forks", encodeStringList(z.forkIds()));
            t.putString("Zone", z.zoneId());
            t.put("Signals", encodeStringList(new TreeSet<>(z.signals())));
            t.put("Tracks", encodeStringList(new TreeSet<>(z.tracks())));
            t.putString("Name", z.name());
            zones.add(t);
        }
        tag.put("Zones", zones);

        var bgs = new ListTag();
        for (var bg : table.blockGates().values()) {
            var t = new CompoundTag();
            t.putString("Area", bg.area());
            t.putString("Id", bg.gateId());
            t.putString("Name", bg.name());
            if (bg.terminalId() != null) t.putUUID("Terminal", bg.terminalId());
            t.put("Profile", encodeProfile(bg.profile()));
            t.put("Approaches", encodeStringList(bg.approachSections()));
            if (!bg.firstArrivalSectionId().isEmpty())
                t.putString("FirstSection", bg.firstArrivalSectionId());
            bgs.add(t);
        }
        tag.put("BlockGates", bgs);

        var routes = new ListTag();
        for (var r : table.routes().values()) {
            var t = new CompoundTag();
            t.putString("Id", r.id());
            t.putString("Area", r.area());
            t.putString("Name", r.name());
            t.putBoolean("Train", r.trainRoute());
            if (r.shortRelease()) t.putBoolean("ShortRelease", true);
            t.putString("Start", r.startPort().encode());
            t.putString("Terminal", r.terminalPort().encode());
            t.putString("ActualEnd", r.actualEndSignalId());
            t.put("Via", encodeStringList(r.viaButtons()));
            t.put("Sections", encodeStringList(r.sections()));
            t.put("Points", encodeBoolMap(r.points()));
            t.put("Flanks", encodeBoolMap(r.flankPoints()));
            t.put("Followers", encodeBoolMap(r.followerPoints()));
            t.put("Conflicts", encodeStringList(r.explicitConflicts()));
            t.put("Approaches", encodeStringList(r.approachSections()));
            var clearance = new ListTag();
            for (var check : r.clearance()) {
                var item = new CompoundTag();
                item.putString("Track", check.track());
                item.putString("Isolator", check.isolator());
                item.putBoolean("Normal", check.isolateNormal());
                clearance.add(item);
            }
            t.put("Clearance", clearance);
            t.putString("Aspect", r.targetAspect());
            if (!r.blockGateId().isEmpty()) t.putString("BlockGate", r.blockGateId());
            if (!r.trackCode().isEmpty()) t.putString("TrackCode", r.trackCode());
            if (!r.direction().isEmpty()) t.putString("Direction", r.direction());
            routes.add(t);
        }
        tag.put("Routes", routes);
        return tag;
    }

    private static CbiInterlockingTable decodeTable(CompoundTag tag) {
        var areas = new LinkedHashSet<>(decodeStringList(tag.getList("ManagedAreas", Tag.TAG_STRING)));

        var signals = new LinkedHashMap<String, SignalEntry>();
        for (var el : tag.getList("Signals", Tag.TAG_COMPOUND)) {
            var t = (CompoundTag) el;
            var s =
                    new SignalEntry(
                            t.getString("Area"),
                            t.getString("Id"),
                            t.getString("Name"),
                            SignalKind.valueOf(t.getString("Kind")),
                            decodeStringList(t.getList("Lamps", Tag.TAG_STRING)),
                            t.getBoolean("Entry"),
                            t.hasUUID("Terminal") ? t.getUUID("Terminal") : null,
                            t.getString("BlockGate"), t.getBoolean("IndicationOnly"));
            if (signals.putIfAbsent(s.signalId(), s) != null) {
                throw new IllegalArgumentException("重复信号机 ID: " + s.signalId());
            }
        }

        var points = new LinkedHashMap<String, PointEntry>();
        for (var el : tag.getList("Points", Tag.TAG_COMPOUND)) {
            var t = (CompoundTag) el;
            var p =
                    new PointEntry(
                            t.getString("Area"),
                            t.getString("Id"),
                            t.getString("Name"),
                            new LinkedHashSet<>(decodeStringList(t.getList("Group", Tag.TAG_STRING))),
                            t.getBoolean("Inverted"),
                            new LinkedHashSet<>(decodeStringList(t.getList("ProtectedSections", Tag.TAG_STRING))));
            if (points.putIfAbsent(p.forkId(), p) != null) {
                throw new IllegalArgumentException("重复道岔 ID: " + p.forkId());
            }
        }

        var sections = new LinkedHashMap<String, SectionEntry>();
        for (var el : tag.getList("Sections", Tag.TAG_COMPOUND)) {
            var t = (CompoundTag) el;
            var s =
                    new SectionEntry(
                            t.getString("Area"),
                            t.getString("Id"),
                            t.getString("Name"),
                            decodeStringList(t.getList("Tracks", Tag.TAG_STRING)));
            if (sections.putIfAbsent(s.sectionId(), s) != null) {
                throw new IllegalArgumentException("重复区段 ID: " + s.sectionId());
            }
        }

        var zones = new ArrayList<ZoneEntry>();
        for (var el : tag.getList("Zones", Tag.TAG_COMPOUND)) {
            var t = (CompoundTag) el;
            zones.add(
                    new ZoneEntry(
                            t.getString("Area"),
                            new LinkedHashSet<>(decodeStringList(t.getList("Forks", Tag.TAG_STRING))),
                            t.getString("Name"), t.getString("Zone"),
                            Set.copyOf(decodeStringList(t.getList("Signals", Tag.TAG_STRING))),
                            Set.copyOf(decodeStringList(t.getList("Tracks", Tag.TAG_STRING)))));
        }

        var blockGates = new LinkedHashMap<String, BlockGateEntry>();
        for (var el : tag.getList("BlockGates", Tag.TAG_COMPOUND)) {
            var t = (CompoundTag) el;
            var bg =
                    new BlockGateEntry(
                            t.getString("Area"),
                            t.getString("Id"),
                            t.getString("Name"),
                            t.hasUUID("Terminal") ? t.getUUID("Terminal") : null,
                            decodeProfile(t.getCompound("Profile")),
                            decodeStringList(t.getList("Approaches", Tag.TAG_STRING)),
                            t.getString("FirstSection"));
            if (blockGates.putIfAbsent(bg.gateId(), bg) != null) {
                throw new IllegalArgumentException("重复站口闭塞门 ID: " + bg.gateId());
            }
        }

        var routes = new ArrayList<RouteEntry>();
        var routeIds = new HashSet<String>();
        for (var el : tag.getList("Routes", Tag.TAG_COMPOUND)) {
            var t = (CompoundTag) el;
            String id = t.getString("Id");
            if (!routeIds.add(id)) throw new IllegalArgumentException("重复进路 ID: " + id);
            var start = (SignalPort) StandardPortId.decode(t.getString("Start"));
            var term = (SignalPort) StandardPortId.decode(t.getString("Terminal"));
            if (!(t.get("Clearance") instanceof ListTag conditions)
                    || !conditions.isEmpty() && conditions.getElementType() != Tag.TAG_COMPOUND)
                throw new IllegalArgumentException("缺少超限绝缘检查表 " + id);
            var clearance = new ArrayList<StationClearance.Check>();
            for (var condition : conditions) {
                var item = (CompoundTag) condition;
                if (!item.contains("Isolator", Tag.TAG_STRING) || !item.contains("Normal", Tag.TAG_BYTE))
                    throw new IllegalArgumentException("超限绝缘检查条件不完整 " + id);
                clearance.add(new StationClearance.Check(item.getString("Track"),
                        item.getString("Isolator"), item.getBoolean("Normal")));
            }
            routes.add(
                    new RouteEntry(
                            id,
                            t.getString("Area"),
                            t.getString("Name"),
                            t.getBoolean("Train"),
                            start,
                            term,
                            t.getString("ActualEnd"),
                            decodeStringList(t.getList("Via", Tag.TAG_STRING)),
                            decodeStringList(t.getList("Sections", Tag.TAG_STRING)),
                            decodeBoolMap(t.getCompound("Points")),
                            decodeBoolMap(t.getCompound("Flanks")),
                            decodeBoolMap(t.getCompound("Followers")),
                            new LinkedHashSet<>(
                                    decodeStringList(t.getList("Conflicts", Tag.TAG_STRING))),
                            decodeStringList(t.getList("Approaches", Tag.TAG_STRING)),
                            t.getString("Aspect"),
                            t.getString("BlockGate"),
                            t.getString("TrackCode"),
                            t.getString("Direction"),
                            t.getBoolean("ShortRelease"), clearance));
        }

        return CbiInterlockingTable.of(
                areas, new DeviceTable(signals, points, sections, zones, blockGates), routes);
    }

    private static CompoundTag encodeHooks(CbiConditionHooks hooks) {
        var root = new CompoundTag();
        root.put("Routes", encodeHookMap(hooks.routeHooks()));
        root.put("Devices", encodeHookMap(hooks.deviceHooks()));
        return root;
    }

    private static CbiConditionHooks decodeHooks(CompoundTag root) {
        return new CbiConditionHooks(
                decodeHookMap(root.getCompound("Routes")),
                decodeHookMap(root.getCompound("Devices")));
    }

    private static CompoundTag encodeHookMap(Map<String, RouteHooks> map) {
        var out = new CompoundTag();
        map.forEach(
                (key, rh) -> {
                    var t = new CompoundTag();
                    for (var slot : HookSlot.values()) {
                        var g = rh.slot(slot);
                        if (g != null) t.put(slot.name(), encodeGraph(g));
                    }
                    if (!t.isEmpty()) out.put(key, t);
                });
        return out;
    }

    private static Map<String, RouteHooks> decodeHookMap(CompoundTag tag) {
        var out = new LinkedHashMap<String, RouteHooks>();
        for (var key : tag.getAllKeys()) {
            var t = tag.getCompound(key);
            var rh = RouteHooks.EMPTY;
            for (var slot : HookSlot.values()) {
                if (t.contains(slot.name(), Tag.TAG_COMPOUND)) {
                    rh = rh.with(slot, decodeGraph(t.getCompound(slot.name())));
                }
            }
            if (!rh.isEmpty()) out.put(key, rh);
        }
        return out;
    }

    private static CompoundTag encodeGraph(LogicGraph graph) {
        var out = new CompoundTag();
        var nodes = new ListTag();
        for (var n : graph.nodes) {
            var nt = new CompoundTag();
            nt.putInt("Id", n.id);
            nt.putString("Op", n.op.name());
            nt.putString("Target", n.target == null ? "" : n.target);
            nt.putString("Port", n.port == null ? "" : n.port);
            nt.putString("Range", n.range == null ? "" : n.range);
            nt.putString("Combine", n.combine == null ? "" : n.combine);
            nt.putString("OutputType", n.outputType == null ? "" : n.outputType);
            nt.putBoolean("Merged", n.merged);
            nt.putInt("X", n.x);
            nt.putInt("Y", n.y);
            nt.putBoolean("Initial", n.initial);
            nt.putInt("SetDelay", n.setDelayTicks);
            nt.putInt("ResetDelay", n.resetDelayTicks);
            nt.putString("Conflict", (n.conflict == null ? Conflict.RESET : n.conflict).name());
            nt.putIntArray("Sources", n.sources.stream().mapToInt(Integer::intValue).toArray());
            if (!n.extra.isEmpty()) {
                var extra = new ListTag();
                n.extra.forEach(
                        (pin, port) -> {
                            var et = new CompoundTag();
                            et.putInt("Pin", pin);
                            et.putString("Port", port);
                            extra.add(et);
                        });
                nt.put("Extra", extra);
            }
            if (!n.also.isEmpty()) nt.put("Also", encodeStringList(n.also));
            if (!n.rows.isEmpty()) {
                var rows = new ListTag();
                for (var r : n.rows) {
                    var rt = new CompoundTag();
                    rt.putString("Band", r.band());
                    rt.putString("Code", r.code());
                    rows.add(rt);
                }
                nt.put("Rows", rows);
            }
            if (!n.bindings.isEmpty()) nt.put("Bindings", encodeStringList(n.bindings));
            nodes.add(nt);
        }
        out.put("Nodes", nodes);
        return out;
    }

    private static LogicGraph decodeGraph(CompoundTag tag) {
        var graph = new LogicGraph();
        var rawNodes = tag.getList("Nodes", Tag.TAG_COMPOUND);
        var idMap = new HashMap<Integer, Integer>();
        var created = new ArrayList<Node>();
        var rawSources = new ArrayList<int[]>();
        for (var el : rawNodes) {
            var nt = (CompoundTag) el;
            int oldId = nt.getInt("Id");
            Op op = Op.valueOf(nt.getString("Op"));
            String target = nt.getString("Target");
            String port = nt.getString("Port");
            int x = nt.getInt("X");
            int y = nt.getInt("Y");
            Node n = graph.add(op, target, port, x, y);
            n.range = nt.getString("Range");
            n.combine = nt.getString("Combine");
            n.outputType = nt.getString("OutputType");
            n.merged = nt.getBoolean("Merged");
            n.initial = nt.getBoolean("Initial");
            n.setDelayTicks = nt.getInt("SetDelay");
            n.resetDelayTicks = nt.getInt("ResetDelay");
            n.conflict = Conflict.valueOf(nt.getString("Conflict"));
            idMap.put(oldId, n.id);
            if (nt.contains("Extra", Tag.TAG_LIST)) {
                for (var ee : nt.getList("Extra", Tag.TAG_COMPOUND)) {
                    var et = (CompoundTag) ee;
                    int newPin = graph.addState(n, et.getString("Port"));
                    idMap.put(et.getInt("Pin"), newPin);
                }
            }
            if (nt.contains("Also", Tag.TAG_LIST)) {
                n.also.addAll(decodeStringList(nt.getList("Also", Tag.TAG_STRING)));
            }
            int[] src = nt.getIntArray("Sources");
            if (op.rules() && nt.contains("Rows", Tag.TAG_LIST)) {
                var rows = nt.getList("Rows", Tag.TAG_COMPOUND);
                for (var re : rows) {
                    var rt = (CompoundTag) re;
                    n.rule(rt.getString("Band"), rt.getString("Code"), 0);
                }
            } else if (op.gate()) {
                while (n.sources.size() < src.length) n.addInput();
            } else if (op == Op.BIND && nt.contains("Bindings", Tag.TAG_LIST)) {
                n.bindings.addAll(decodeStringList(nt.getList("Bindings", Tag.TAG_STRING)));
                while (n.sources.size() < n.bindings.size()) n.sources.add(0);
            }
            created.add(n);
            rawSources.add(src);
        }
        for (int i = 0; i < created.size(); i++) {
            Node n = created.get(i);
            int[] src = rawSources.get(i);
            for (int j = 0; j < src.length && j < n.sources.size(); j++) {
                int mapped = src[j] == 0 ? 0 : idMap.getOrDefault(src[j], 0);
                graph.wire(mapped, n, j);
            }
        }
        return graph;
    }

    private static ListTag encodeSites(Map<String, CbiPlan.Site> sites) {
        var list = new ListTag();
        sites.forEach(
                (key, site) -> {
                    var t = new CompoundTag();
                    t.putString("Key", key);
                    var d = site.device();
                    t.putString("DevId", d.id());
                    t.putString("DevKind", d.kind().name());
                    t.putString("DevArea", d.area());
                    t.putString("DevTitle", d.title());
                    if (d.point() != null) t.put("DevPoint", encodeVec3(d.point()));
                    if (site.gate() != null) t.put("Gate", encodeGate(site.gate()));
                    if (!site.ends().isEmpty()) {
                        var ends = new ListTag();
                        for (var e : site.ends()) {
                            var et = new CompoundTag();
                            et.putString("Joint", e.joint());
                            et.putBoolean("Inc", e.increasing());
                            ends.add(et);
                        }
                        t.put("Ends", ends);
                    }
                    if (site.joint() != null) t.put("Joint", encodePoint(site.joint()));
                    t.putInt("Slot", site.machineSlot());
                    t.putBoolean("Inverted", site.inverted());
                    t.put("Profile", encodeProfile(site.profile()));
                    list.add(t);
                });
        return list;
    }

    private static Map<String, CbiPlan.Site> decodeSites(ListTag list) {
        var out = new LinkedHashMap<String, CbiPlan.Site>();
        for (var el : list) {
            var t = (CompoundTag) el;
            String key = t.getString("Key");
            var dev =
                    new InterlockingPlan.Device(
                            t.getString("DevId"),
                            Kind.valueOf(t.getString("DevKind")),
                            t.getString("DevArea"),
                            t.getString("DevTitle"),
                            t.contains("DevPoint", Tag.TAG_COMPOUND)
                                    ? decodeVec3(t.getCompound("DevPoint"))
                                    : null);
            var gate = t.contains("Gate", Tag.TAG_COMPOUND) ? decodeGate(t.getCompound("Gate")) : null;
            var ends = new ArrayList<JointEnd>();
            if (t.contains("Ends", Tag.TAG_LIST)) {
                for (var ee : t.getList("Ends", Tag.TAG_COMPOUND)) {
                    var et = (CompoundTag) ee;
                    ends.add(new JointEnd(et.getString("Joint"), et.getBoolean("Inc")));
                }
            }
            var joint =
                    t.contains("Joint", Tag.TAG_COMPOUND)
                            ? decodePoint(t.getCompound("Joint"))
                            : null;
            var site =
                    new CbiPlan.Site(
                            dev,
                            gate,
                            ends,
                            joint,
                            t.getInt("Slot"),
                            t.getBoolean("Inverted"),
                            decodeProfile(t.getCompound("Profile")));
            out.put(key, site);
        }
        return out;
    }

    private static ListTag encodeChannels(List<ChannelKey> channels) {
        var list = new ListTag();
        for (var ch : channels) {
            var t = new CompoundTag();
            t.putString("Dim", ch.dimension());
            if (ch.local() != null) {
                t.putBoolean("Local", true);
                t.putUUID("Term", ch.local().terminalId());
                t.putString("Port", ch.local().port().name());
                t.putString("Dir", ch.local().direction().name());
            } else {
                t.putBoolean("Local", false);
                t.putString("Boundary", ch.boundary());
                t.putString("Slot", ch.slot());
            }
            list.add(t);
        }
        return list;
    }

    private static List<ChannelKey> decodeChannels(ListTag list) {
        var out = new ArrayList<ChannelKey>();
        for (var el : list) {
            var t = (CompoundTag) el;
            String dim = t.getString("Dim");
            if (t.getBoolean("Local")) {
                out.add(
                        ChannelKey.terminal(
                                dim,
                                t.getUUID("Term"),
                                ChannelKey.Port.valueOf(t.getString("Port")),
                                ChannelKey.Direction.valueOf(t.getString("Dir"))));
            } else {
                out.add(new ChannelKey(dim, t.getString("Boundary"), t.getString("Slot")));
            }
        }
        return out;
    }

    private static CompoundTag encodeProfile(StationDesign.Profile p) {
        var t = new CompoundTag();
        t.putString("Layout", p.layout().name());
        t.putString("Use", p.use().name());
        t.putString("Equip", p.equipment().name());
        t.putString("Detect", p.detection().name());
        t.putString("Mode", p.mode().name());
        t.putBoolean("Reverse", p.reverse());
        t.putBoolean("Minor", p.minor());
        return t;
    }

    private static StationDesign.Profile decodeProfile(CompoundTag t) {
        if (t == null || t.isEmpty()) return StationDesign.Profile.EMPTY;
        return new StationDesign.Profile(
                StationDesign.LineLayout.valueOf(t.getString("Layout")),
                StationDesign.Use.valueOf(t.getString("Use")),
                StationDesign.BlockEquipment.valueOf(t.getString("Equip")),
                StationDesign.Detection.valueOf(t.getString("Detect")),
                StationDesign.BlockMode.valueOf(t.getString("Mode")),
                t.getBoolean("Reverse"),
                t.getBoolean("Minor"));
    }

    private static CompoundTag encodeGate(SurveyRails.Gate g) {
        var t = new CompoundTag();
        t.put("Point", encodePoint(g.point()));
        t.putBoolean("Fwd", g.forward());
        t.putString("Kind", g.kind().name());
        t.putUUID("Id", g.id());
        t.putString("Number", g.number() == null ? "" : g.number());
        if (g.configuration() != null)
            t.put("Cfg", SignalConfigurationCodec.write(g.configuration()));
        if (g.terminal() != null) t.put("Term", SurveyDocumentCodec.terminal(g.terminal()));
        return t;
    }

    private static SurveyRails.Gate decodeGate(CompoundTag t) {
        var cfg =
                t.contains("Cfg", Tag.TAG_COMPOUND)
                        ? SignalConfigurationCodec.read(t.getCompound("Cfg"))
                        : null;
        var term =
                t.contains("Term", Tag.TAG_COMPOUND)
                        ? SurveyDocumentCodec.terminal(t.getCompound("Term"))
                        : null;
        return new SurveyRails.Gate(
                decodePoint(t.getCompound("Point")),
                t.getBoolean("Fwd"),
                SignalKind.valueOf(t.getString("Kind")),
                t.getUUID("Id"),
                t.getString("Number"),
                cfg,
                term);
    }

    private static CompoundTag encodePoint(SurveyRails.Point p) {
        var t = new CompoundTag();
        t.putString("Edge", p.edge());
        t.putDouble("At", p.at());
        t.put("Xyz", encodeVec3(p.xyz()));
        t.putString("Addr", p.address() == null ? "" : p.address());
        return t;
    }

    private static SurveyRails.Point decodePoint(CompoundTag t) {
        return new SurveyRails.Point(
                t.getString("Edge"),
                t.getDouble("At"),
                decodeVec3(t.getCompound("Xyz")),
                t.getString("Addr"));
    }

    private static CompoundTag encodeVec3(Vec3 v) {
        var t = new CompoundTag();
        t.putDouble("X", v.x);
        t.putDouble("Y", v.y);
        t.putDouble("Z", v.z);
        return t;
    }

    private static Vec3 decodeVec3(CompoundTag t) {
        return new Vec3(t.getDouble("X"), t.getDouble("Y"), t.getDouble("Z"));
    }

    private static ListTag encodeStringList(Collection<String> values) {
        var list = new ListTag();
        for (var v : values) list.add(StringTag.valueOf(v));
        return list;
    }

    private static List<String> decodeStringList(ListTag list) {
        var out = new ArrayList<String>(list.size());
        for (var el : list) out.add(el.getAsString());
        return out;
    }

    private static CompoundTag encodeBoolMap(Map<String, Boolean> map) {
        var t = new CompoundTag();
        map.forEach(t::putBoolean);
        return t;
    }

    private static Map<String, Boolean> decodeBoolMap(CompoundTag t) {
        var out = new LinkedHashMap<String, Boolean>();
        for (var k : t.getAllKeys()) out.put(k, t.getBoolean(k));
        return out;
    }
}
