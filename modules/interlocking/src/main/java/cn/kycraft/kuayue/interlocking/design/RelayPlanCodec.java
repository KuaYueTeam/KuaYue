package cn.kycraft.kuayue.interlocking.design;

import cn.kycraft.kuayue.storage.RailwayNbt;

import static cn.kycraft.kuayue.interlocking.design.InterlockingProject.Page;
import static cn.kycraft.kuayue.interlocking.design.LogicGraph.*;
import static cn.kycraft.kuayue.interlocking.design.RelayPlan.*;

import cn.kycraft.kuayue.interlocking.plan.InterlockingPlan;
import cn.kycraft.kuayue.interlocking.plan.Td5Layout;

import com.google.gson.*;
import com.google.gson.reflect.TypeToken;

import net.minecraft.nbt.*;

import java.io.*;
import java.lang.reflect.Type;
import java.util.*;

/**
 * Versioned compiler-product format using compact binary NBT with interned string/page/source/schema
 * tables, separate from editable project and live state.
 */
final class RelayPlanCodec {
    static final int VERSION = 10;
    private static final int MAX_DEF_BYTES = 32 << 20;
    private static final Gson JSON =
            RailwayNbt.builder()
                    .registerTypeHierarchyAdapter(GraphType.class, new Shapes())
                    .create();
    private static final Type SITE_MAP_TYPE =
            new TypeToken<LinkedHashMap<String, Site>>() {}.getType();
    private static final Type PANEL_LIST_TYPE =
            new TypeToken<ArrayList<Td5Layout>>() {}.getType();
    private static final Type PANEL_ELEMENT_MAP_TYPE =
            new TypeToken<LinkedHashMap<String, Td5Layout.Element>>() {}.getType();

    private RelayPlanCodec() {}

    static CompoundTag encode(RelayPlan plan) {
        var root = new CompoundTag();
        RailwayNbt.stamp(root, VERSION);
        byte[] cached = plan.cachedDefinitionBytes();
        if (cached == null) {
            cached = writeDefinitionTag(encodeDefinitionTag(plan.definition()));
            // Do not issue a drawing which this version cannot restore after a server restart.
            checkDefinitionSize(cached);
            plan.cacheDefinitionBytes(cached);
        }
        root.putByteArray("Definition", cached.clone());
        var source = plan.source();
        if (!source.isEmpty()) root.put("Source", source);
        return root;
    }

    static byte[] writeDefinitionTag(CompoundTag tag) {
        try {
            var baos = new ByteArrayOutputStream(65536);
            try (var out = new DataOutputStream(baos)) {
                NbtIo.write(tag, out);
            }
            return baos.toByteArray();
        } catch (IOException e) {
            throw new UncheckedIOException("Failed to encode relay definition NBT", e);
        }
    }

    static CompoundTag readDefinitionTag(byte[] bytes) {
        try (var in = new DataInputStream(new ByteArrayInputStream(bytes))) {
            return NbtIo.read(in, NbtAccounter.create(64L << 20));
        } catch (IOException e) {
            throw new IllegalArgumentException("Invalid compiled relay definition NBT", e);
        }
    }

    private static void checkDefinitionSize(byte[] bytes) {
        if (bytes.length == 0 || bytes.length > MAX_DEF_BYTES)
            throw new IllegalArgumentException("6502 编译图纸为空或超过 32 MiB，无法装机");
    }

    static RelayPlan decode(CompoundTag root) {
        if (!RailwayNbt.isVersion(root, VERSION))
            throw new IllegalArgumentException(
                    "Unsupported compiled interlocking version " + root.get("SchemaVersion"));
        byte[] bytes = root.getByteArray("Definition");
        checkDefinitionSize(bytes);
        try {
            var definition = Objects.requireNonNull(decodeDefinitionTag(readDefinitionTag(bytes)));
            validate(definition);
            TerminalPorts.validate(definition);
            if (root.contains("Source")) {
                var project = DesignFiles.decode(root.getCompound("Source"));
                require(
                        project.sheets.stream()
                                .map(s -> s.id())
                                .toList()
                                .equals(
                                        definition.sheets().stream()
                                                .map(RelayPlan.Sheet::id)
                                                .toList()),
                        "managed source");
                if (!definition.sites().keySet().equals(project.objects.keySet()))
                    throw new IllegalArgumentException("现场对象与设计源不符");
                for (var entry : project.station.ends.entrySet()) {
                    var gate = entry.getKey();
                    var site = definition.sites().get(gate);
                    require(
                            project.plan.signals.get(gate).equals(site.gate())
                                    && project.station.profile(gate).equals(site.profile()),
                            "station wiring");
                }
                require(Station6502.blockProblems(project).isEmpty(), "source direction");
                // An empty saved port table can itself be the mismatch.
                var check = new RelayCompiler(project);
                require(
                        check.externalReads.equals(definition.externalReads())
                                && check.externalWrites.equals(definition.externalWrites())
                                && check.lineLinks.equals(definition.lineLinks())
                                && check.axleBindings.equals(definition.axleBindings())
                                && check.portBindings.equals(definition.portBindings())
                                && check.indications.equals(definition.indications()),
                        "source ports");
            }
            return new RelayPlan(definition, root.getCompound("Source"));
        } catch (RuntimeException invalid) {
            throw new IllegalArgumentException("Invalid compiled relay definition", invalid);
        }
    }

    // ==================== Compact NBT Writer ====================

    private static final class Pool {
        final Map<String, Integer> strMap = new HashMap<>();
        final List<String> strs = new ArrayList<>();
        final Map<Page, Integer> pageMap = new HashMap<>();
        final List<Integer> pages = new ArrayList<>(); // pairs (ownerIdx, memberIdx)
        final Map<CircuitNetwork.Source, Integer> srcMap = new HashMap<>();
        final List<Integer> srcs = new ArrayList<>(); // triples (ownerIdx, circuitIdx, node)

        int str(String s) {
            if (s == null) return -1;
            Integer id = strMap.get(s);
            if (id != null) return id;
            int next = strs.size();
            strMap.put(s, next);
            strs.add(s);
            return next;
        }

        int page(Page p) {
            if (p == null) return -1;
            Integer id = pageMap.get(p);
            if (id != null) return id;
            int next = pages.size() / 2;
            pageMap.put(p, next);
            pages.add(str(p.owner()));
            pages.add(str(p.member()));
            return next;
        }

        int src(CircuitNetwork.Source s) {
            if (s == null) return -1;
            Integer id = srcMap.get(s);
            if (id != null) return id;
            int next = srcs.size() / 3;
            srcMap.put(s, next);
            srcs.add(str(s.owner()));
            srcs.add(str(s.circuit()));
            srcs.add(s.node());
            return next;
        }

        ListTag freezeStrings() {
            var list = new ListTag();
            for (var s : strs) list.add(StringTag.valueOf(s));
            return list;
        }

        int[] freezePages() {
            return toIntArray(pages);
        }

        int[] freezeSources() {
            return toIntArray(srcs);
        }
    }

    private static int[] toIntArray(List<Integer> list) {
        int[] arr = new int[list.size()];
        for (int i = 0; i < arr.length; i++) arr[i] = list.get(i);
        return arr;
    }

    private static void writeVarInt(ByteArrayOutputStream out, int value) {
        int v = value;
        while ((v & ~0x7F) != 0) {
            out.write((v & 0x7F) | 0x80);
            v >>>= 7;
        }
        out.write(v);
    }

    private static int readVarInt(byte[] data, int[] pos) {
        int result = 0, shift = 0;
        while (true) {
            if (pos[0] >= data.length)
                throw new IllegalArgumentException("Truncated expression stream");
            int b = data[pos[0]++] & 0xFF;
            result |= (b & 0x7F) << shift;
            if ((b & 0x80) == 0) return result;
            shift += 7;
            if (shift > 35) throw new IllegalArgumentException("Malformed varint");
        }
    }

    private static void writeExpr(ByteArrayOutputStream out, Expr e, Pool pool) {
        writeVarInt(out, pool.str(e.op() == null ? null : e.op().name()) + 1);
        writeVarInt(out, pool.page(e.ref()) + 1);
        writeVarInt(out, e.group());
        writeVarInt(out, e.parts().size());
        for (var p : e.parts()) writeExpr(out, p, pool);
    }

    private static Expr readExpr(byte[] data, int[] pos, String[] strs, Page[] pages) {
        int opIdx = readVarInt(data, pos) - 1;
        Op op = opIdx < 0 ? null : Op.valueOf(strs[opIdx]);
        int refIdx = readVarInt(data, pos) - 1;
        Page ref = refIdx < 0 ? null : pages[refIdx];
        int group = readVarInt(data, pos);
        int partCount = readVarInt(data, pos);
        if (partCount < 0 || partCount > 100000)
            throw new IllegalArgumentException("Invalid expr part count");
        if (partCount == 0) return new Expr(op, ref, List.of(), group);
        var parts = new ArrayList<Expr>(partCount);
        for (int i = 0; i < partCount; i++) parts.add(readExpr(data, pos, strs, pages));
        return new Expr(op, ref, parts, group);
    }

    private static CompoundTag encodeOutput(Output o, Pool pool) {
        var t = new CompoundTag();
        t.putInt("op", pool.str(o.op() == null ? null : o.op().name()));
        t.putBoolean("i", o.initial());
        t.putInt("cf", pool.str(o.conflict() == null ? null : o.conflict().name()));
        t.putInt("sd", o.setDelayTicks());
        t.putInt("rd", o.resetDelayTicks());
        t.putInt("tp", pool.str(o.type()));
        if (o.relay() != null) t.putInt("rl", pool.str(o.relay().name()));
        if (!o.rules().isEmpty()) {
            var rArr = new int[o.rules().size() * 3];
            for (int i = 0; i < o.rules().size(); i++) {
                var r = o.rules().get(i);
                rArr[i * 3] = pool.str(r.key());
                rArr[i * 3 + 1] = pool.str(r.band());
                rArr[i * 3 + 2] = pool.str(r.code());
            }
            t.putIntArray("ru", rArr);
        }
        if (!o.defaults().isEmpty()) {
            var dArr = new int[o.defaults().size() * 2];
            int idx = 0;
            for (var e : o.defaults().entrySet()) {
                dArr[idx++] = pool.str(e.getKey());
                dArr[idx++] = pool.str(e.getValue());
            }
            t.putIntArray("df", dArr);
        }
        if (!o.labels().isEmpty()) {
            var lArr = new int[o.labels().size()];
            for (int i = 0; i < lArr.length; i++) lArr[i] = pool.str(o.labels().get(i));
            t.putIntArray("lb", lArr);
        }
        return t;
    }

    private static Output decodeOutput(CompoundTag t, String[] strs) {
        int opIdx = t.getInt("op");
        Op op = opIdx < 0 ? null : Op.valueOf(strs[opIdx]);
        int cfIdx = t.getInt("cf");
        Conflict cf = cfIdx < 0 ? null : Conflict.valueOf(strs[cfIdx]);
        RelayKind relay = t.contains("rl") ? RelayKind.valueOf(strs[t.getInt("rl")]) : null;
        var rules = new ArrayList<Rule>();
        if (t.contains("ru")) {
            int[] rArr = t.getIntArray("ru");
            for (int i = 0; i + 2 < rArr.length; i += 3) {
                rules.add(
                        new Rule(
                                getStr(strs, rArr[i]),
                                getStr(strs, rArr[i + 1]),
                                getStr(strs, rArr[i + 2])));
            }
        }
        var defaults = new LinkedHashMap<String, String>();
        if (t.contains("df")) {
            int[] dArr = t.getIntArray("df");
            for (int i = 0; i + 1 < dArr.length; i += 2) {
                defaults.put(getStr(strs, dArr[i]), getStr(strs, dArr[i + 1]));
            }
        }
        var labels = new ArrayList<String>();
        if (t.contains("lb")) {
            for (int li : t.getIntArray("lb")) labels.add(getStr(strs, li));
        }
        return new Output(
                op,
                t.getBoolean("i"),
                cf,
                t.getInt("sd"),
                t.getInt("rd"),
                getStr(strs, t.getInt("tp")),
                rules,
                defaults,
                labels,
                relay);
    }

    private static ListTag encodeWindings(Map<Page, Winding> map, Pool pool) {
        var list = new ListTag();
        var exprOut = new ByteArrayOutputStream(256);
        for (var e : map.entrySet()) {
            var w = e.getValue();
            var wt = new CompoundTag();
            wt.putInt("k", pool.page(e.getKey()));
            wt.putInt("p", pool.page(w.page()));
            wt.put("o", encodeOutput(w.out(), pool));
            exprOut.reset();
            writeVarInt(exprOut, w.rows().size());
            for (var r : w.rows()) writeExpr(exprOut, r, pool);
            wt.putByteArray("r", exprOut.toByteArray());
            list.add(wt);
        }
        return list;
    }

    private static Map<Page, Winding> decodeWindings(ListTag list, String[] strs, Page[] pages) {
        var map = new LinkedHashMap<Page, Winding>(list.size() * 2 + 1);
        for (int i = 0; i < list.size(); i++) {
            var wt = list.getCompound(i);
            Page key = pages[wt.getInt("k")];
            Page wPage = pages[wt.getInt("p")];
            var out = decodeOutput(wt.getCompound("o"), strs);
            byte[] rBytes = wt.getByteArray("r");
            int[] pos = {0};
            int rowCount = readVarInt(rBytes, pos);
            var rows = new ArrayList<Expr>(rowCount);
            for (int r = 0; r < rowCount; r++) rows.add(readExpr(rBytes, pos, strs, pages));
            map.put(key, new Winding(wPage, out, rows));
        }
        return map;
    }

    private static CompoundTag encodeGraphType(GraphType type, Pool pool) {
        var t = new CompoundTag();
        if (type == GraphType.Scalar.BOOL) {
            t.putByte("k", (byte) 0);
        } else if (type instanceof GraphType.Enumeration en) {
            t.putByte("k", (byte) 1);
            t.putInt("id", pool.str(en.id()));
            var ch = new int[en.choices().size()];
            for (int i = 0; i < ch.length; i++) ch[i] = pool.str(en.choices().get(i));
            t.putIntArray("c", ch);
        } else if (type instanceof GraphType.Bundle b) {
            t.putByte("k", (byte) 2);
            var fields = new ListTag();
            for (var e : b.fields().entrySet()) {
                var ft = encodeGraphType(e.getValue(), pool);
                ft.putInt("n", pool.str(e.getKey()));
                fields.add(ft);
            }
            t.put("f", fields);
        } else {
            throw new IllegalArgumentException("Unknown graph value shape");
        }
        return t;
    }

    private static GraphType decodeGraphType(CompoundTag t, String[] strs) {
        return switch (t.getByte("k")) {
            case 0 -> GraphType.Scalar.BOOL;
            case 1 -> {
                var choices = new ArrayList<String>();
                for (int ci : t.getIntArray("c")) choices.add(getStr(strs, ci));
                yield new GraphType.Enumeration(getStr(strs, t.getInt("id")), choices);
            }
            case 2 -> {
                var fields = new LinkedHashMap<String, GraphType>();
                var list = t.getList("f", Tag.TAG_COMPOUND);
                for (int i = 0; i < list.size(); i++) {
                    var ft = list.getCompound(i);
                    fields.put(getStr(strs, ft.getInt("n")), decodeGraphType(ft, strs));
                }
                yield new GraphType.Bundle(fields);
            }
            default -> throw new IllegalArgumentException("Unknown graph value shape");
        };
    }

    private static CompoundTag encodeSchema(ObjectSchema s, Pool pool) {
        var t = new CompoundTag();
        t.putInt("k", pool.str(s.kind().name()));
        var lamps = new int[s.lamps().size()];
        for (int i = 0; i < lamps.length; i++) lamps[i] = pool.str(s.lamps().get(i));
        t.putIntArray("l", lamps);
        var members = new ListTag();
        for (var e : s.members().entrySet()) {
            var f = e.getValue();
            var mt = new CompoundTag();
            mt.putInt("mk", pool.str(e.getKey()));
            mt.putInt("id", pool.str(f.id()));
            mt.put("t", encodeGraphType(f.type(), pool));
            mt.putInt("a", pool.str(f.access().name()));
            mt.putBoolean("h", f.hidden());
            members.add(mt);
        }
        t.put("m", members);
        return t;
    }

    private static ObjectSchema decodeSchema(CompoundTag t, String[] strs) {
        var kind = InterlockingPlan.Kind.valueOf(strs[t.getInt("k")]);
        var lamps = new ArrayList<String>();
        for (int li : t.getIntArray("l")) lamps.add(getStr(strs, li));
        var members = new LinkedHashMap<String, ObjectSchema.Field>();
        var list = t.getList("m", Tag.TAG_COMPOUND);
        for (int i = 0; i < list.size(); i++) {
            var mt = list.getCompound(i);
            var key = getStr(strs, mt.getInt("mk"));
            var field =
                    new ObjectSchema.Field(
                            getStr(strs, mt.getInt("id")),
                            decodeGraphType(mt.getCompound("t"), strs),
                            ObjectSchema.Access.valueOf(strs[mt.getInt("a")]),
                            mt.getBoolean("h"));
            members.put(key, field);
        }
        return new ObjectSchema(kind, members, lamps);
    }

    private static CompoundTag encodeChannel(ChannelKey ch, Pool pool) {
        var t = new CompoundTag();
        t.putInt("d", pool.str(ch.dimension()));
        t.putInt("b", pool.str(ch.boundary()));
        t.putInt("s", pool.str(ch.slot()));
        if (ch.local() != null) {
            var loc = ch.local();
            t.putUUID("u", loc.terminalId());
            t.putInt("pt", pool.str(loc.port().name()));
            t.putInt("dr", pool.str(loc.direction().name()));
        }
        return t;
    }

    private static ChannelKey decodeChannel(CompoundTag t, String[] strs) {
        ChannelKey.LocalPort local = null;
        if (t.hasUUID("u")) {
            local =
                    new ChannelKey.LocalPort(
                            t.getUUID("u"),
                            ChannelKey.Port.valueOf(strs[t.getInt("pt")]),
                            ChannelKey.Direction.valueOf(strs[t.getInt("dr")]));
        }
        return new ChannelKey(
                getStr(strs, t.getInt("d")),
                getStr(strs, t.getInt("b")),
                getStr(strs, t.getInt("s")),
                local);
    }

    private static String getStr(String[] strs, int idx) {
        return idx < 0 ? null : strs[idx];
    }

    private static int[] encodeStringPairs(Map<String, String> map, Pool pool) {
        int[] arr = new int[map.size() * 2];
        int i = 0;
        for (var e : map.entrySet()) {
            arr[i++] = pool.str(e.getKey());
            arr[i++] = pool.str(e.getValue());
        }
        return arr;
    }

    private static Map<String, String> decodeStringPairs(int[] arr, String[] strs) {
        var map = new LinkedHashMap<String, String>(arr.length + 1);
        for (int i = 0; i + 1 < arr.length; i += 2) {
            map.put(getStr(strs, arr[i]), getStr(strs, arr[i + 1]));
        }
        return map;
    }

    private static int[] encodeStringListMap(Map<String, List<String>> map, Pool pool) {
        var buf = new ArrayList<Integer>(map.size() * 3);
        for (var e : map.entrySet()) {
            buf.add(pool.str(e.getKey()));
            buf.add(e.getValue().size());
            for (var v : e.getValue()) buf.add(pool.str(v));
        }
        return toIntArray(buf);
    }

    private static Map<String, List<String>> decodeStringListMap(int[] arr, String[] strs) {
        var map = new LinkedHashMap<String, List<String>>();
        int i = 0;
        while (i < arr.length) {
            String key = getStr(strs, arr[i++]);
            int n = arr[i++];
            var list = new ArrayList<String>(n);
            for (int j = 0; j < n; j++) list.add(getStr(strs, arr[i++]));
            map.put(key, list);
        }
        return map;
    }

    private static CompoundTag encodeDefinitionTag(RelayPlan.Definition d) {
        var pool = new Pool();
        var root = new CompoundTag();
        root.putInt("R", d.racks());

        // rackOf
        var rO = new int[d.rackOf().size() * 2];
        int idx = 0;
        for (var e : d.rackOf().entrySet()) {
            rO[idx++] = pool.str(e.getKey());
            rO[idx++] = e.getValue();
        }
        root.putIntArray("rO", rO);

        // sockets (7 ints per socket)
        var sk = new int[d.sockets().size() * 7];
        for (int i = 0; i < d.sockets().size(); i++) {
            var s = d.sockets().get(i);
            int o = i * 7;
            sk[o] = pool.page(s.page());
            sk[o + 1] = pool.str(s.label());
            sk[o + 2] = pool.str(s.type().name());
            sk[o + 3] = s.rack();
            sk[o + 4] = s.layer();
            sk[o + 5] = s.hole();
            sk[o + 6] = s.copy();
        }
        root.putIntArray("sk", sk);

        // coils & outputs
        root.put("co", encodeWindings(d.coils(), pool));
        root.put("ou", encodeWindings(d.outputs(), pool));

        // logic
        var lgKeys = new int[d.logic().size()];
        var lgBytes = new ByteArrayOutputStream(d.logic().size() * 16 + 16);
        idx = 0;
        for (var e : d.logic().entrySet()) {
            lgKeys[idx++] = pool.page(e.getKey());
            writeExpr(lgBytes, e.getValue(), pool);
        }
        root.putIntArray("lgK", lgKeys);
        root.putByteArray("lgE", lgBytes.toByteArray());

        // supply
        var spKeys = new int[d.supply().size()];
        var spBytes = new ByteArrayOutputStream(d.supply().size() * 16 + 16);
        idx = 0;
        for (var e : d.supply().entrySet()) {
            spKeys[idx++] = pool.src(e.getKey());
            writeExpr(spBytes, e.getValue(), pool);
        }
        root.putIntArray("spK", spKeys);
        root.putByteArray("spE", spBytes.toByteArray());

        // counts
        var ct = new int[d.counts().size() * 2];
        idx = 0;
        for (var e : d.counts().entrySet()) {
            ct[idx++] = pool.page(e.getKey());
            ct[idx++] = e.getValue();
        }
        root.putIntArray("ct", ct);

        // uses
        var usBuf = new ArrayList<Integer>(d.uses().size() * 4);
        for (var e : d.uses().entrySet()) {
            usBuf.add(pool.page(e.getKey()));
            usBuf.add(e.getValue().size());
            for (var u : e.getValue()) usBuf.add(pool.page(u));
        }
        root.putIntArray("us", toIntArray(usBuf));

        // network
        var nw = new CompoundTag();
        var eBuf = new ArrayList<Integer>(d.network().edges().size() * 8);
        for (var e : d.network().edges().entrySet()) {
            eBuf.add(pool.page(e.getKey()));
            eBuf.add(e.getValue().size());
            for (var path : e.getValue()) {
                eBuf.add(pool.page(path.to()));
                eBuf.add(pool.src(path.control()));
                eBuf.add(path.inverted() ? 1 : 0);
            }
        }
        nw.putIntArray("e", toIntArray(eBuf));
        var fBuf = new ArrayList<Integer>(d.network().feeds().size() * 3);
        for (var e : d.network().feeds().entrySet()) {
            fBuf.add(pool.page(e.getKey()));
            fBuf.add(e.getValue().size());
            for (var s : e.getValue()) fBuf.add(pool.src(s));
        }
        nw.putIntArray("f", toIntArray(fBuf));
        root.put("nw", nw);

        // terminals
        var tm = new int[d.terminals().size()];
        for (int i = 0; i < tm.length; i++) tm[i] = pool.str(d.terminals().get(i));
        root.putIntArray("tm", tm);

        // departures
        var dp = new ListTag();
        for (var e : d.departures().entrySet()) {
            var disp = e.getValue();
            var dt = new CompoundTag();
            dt.putInt("o", pool.str(e.getKey()));
            dt.putInt("d", disp.directions());
            var ind = new int[disp.indicated().size()];
            for (int i = 0; i < ind.length; i++) ind[i] = pool.page(disp.indicated().get(i));
            dt.putIntArray("i", ind);
            var ex = new int[disp.exits().size() * 2];
            int ei = 0;
            for (var xe : disp.exits().entrySet()) {
                ex[ei++] = pool.page(xe.getKey());
                ex[ei++] = pool.str(xe.getValue());
            }
            dt.putIntArray("x", ex);
            dp.add(dt);
        }
        root.put("dp", dp);

        // indicators
        var inBuf = new ArrayList<Integer>();
        for (var e : d.indicators().entrySet()) {
            inBuf.add(pool.str(e.getKey()));
            inBuf.add(e.getValue().size());
            for (var p : e.getValue()) inBuf.add(pool.page(p));
        }
        root.putIntArray("in", toIntArray(inBuf));

        // schemas (deduplicated pool)
        var scPoolMap = new HashMap<ObjectSchema, Integer>();
        var scPoolList = new ListTag();
        var scArr = new int[d.schemas().size() * 2];
        idx = 0;
        for (var e : d.schemas().entrySet()) {
            var s = e.getValue();
            Integer sId = scPoolMap.get(s);
            if (sId == null) {
                sId = scPoolList.size();
                scPoolMap.put(s, sId);
                scPoolList.add(encodeSchema(s, pool));
            }
            scArr[idx++] = pool.str(e.getKey());
            scArr[idx++] = sId;
        }
        root.put("scP", scPoolList);
        root.putIntArray("sc", scArr);

        // recipients
        root.putIntArray("rc", encodeStringListMap(d.recipients(), pool));

        // sheets
        var sh = new ListTag();
        for (var s : d.sheets()) {
            var st = new CompoundTag();
            if (s.id() != null) st.putUUID("id", s.id());
            if (s.stationId() != null) st.putUUID("st", s.stationId());
            st.putInt("n", pool.str(s.name()));
            sh.add(st);
        }
        root.put("sh", sh);

        // names, titles, codes, hosts
        root.putIntArray("nm", encodeStringPairs(d.names(), pool));
        var tt = new int[d.titles().size() * 2];
        idx = 0;
        for (var e : d.titles().entrySet()) {
            tt[idx++] = pool.page(e.getKey());
            tt[idx++] = pool.str(e.getValue());
        }
        root.putIntArray("tt", tt);
        root.putIntArray("cd", encodeStringPairs(d.codes(), pool));
        root.putIntArray("hs", encodeStringPairs(d.hosts(), pool));

        // externalReads
        var eR = new ListTag();
        for (var e : d.externalReads().entrySet()) {
            var r = e.getValue();
            var rt = new CompoundTag();
            rt.putInt("k", pool.page(e.getKey()));
            rt.putInt("p", pool.page(r.page()));
            rt.put("c", encodeChannel(r.channel(), pool));
            rt.putBoolean("a", r.all());
            rt.putBoolean("i", r.initial());
            rt.putBoolean("l", r.requireLinked());
            eR.add(rt);
        }
        root.put("eR", eR);

        // externalWrites
        var eW = new ListTag();
        var ewExpr = new ByteArrayOutputStream(64);
        for (var w : d.externalWrites()) {
            var wt = new CompoundTag();
            wt.put("c", encodeChannel(w.channel(), pool));
            wt.putInt("s", pool.str(w.sourceOwner()));
            wt.putInt("t", pool.str(w.terminalDevice()));
            ewExpr.reset();
            writeExpr(ewExpr, w.expr(), pool);
            wt.putByteArray("e", ewExpr.toByteArray());
            eW.add(wt);
        }
        root.put("eW", eW);
        var links = new ListTag();
        for (var link : d.lineLinks()) {
            var tag = new CompoundTag();
            tag.putString("Dim", link.dimension());
            tag.putUUID("A", link.a());
            tag.putUUID("B", link.b());
            tag.putInt("AB", link.forward());
            tag.putInt("BA", link.reverse());
            links.add(tag);
        }
        root.put("Lines", links);

        // axleBindings
        var aB = new ListTag();
        for (var a : d.axleBindings()) {
            var at = new CompoundTag();
            at.put("c", encodeChannel(a.channel(), pool));
            at.putInt("d", pool.str(a.deviceId()));
            at.putBoolean("p", a.intoIntervalPositive());
            at.putInt("hP", pool.page(a.healthyPage()));
            at.putInt("cP", pool.page(a.clearPage()));
            at.putInt("oP", pool.page(a.occupiedPage()));
            if (a.headId() != null) at.putUUID("hI", a.headId());
            at.putInt("rP", pool.page(a.resetCmdPage()));
            aB.add(at);
        }
        root.put("aB", aB);

        // portBindings
        var pB = new ListTag();
        for (var b : d.portBindings()) {
            var bt = new CompoundTag();
            bt.putInt("k", pool.str(b.elementKey()));
            bt.putInt("p", pool.str(b.primaryPort().encode()));
            if (!b.memberForks().isEmpty()) {
                var fArr = new int[b.memberForks().size()];
                int fi = 0;
                for (String fork : b.memberForks()) fArr[fi++] = pool.str(fork);
                bt.putIntArray("f", fArr);
            }
            bt.putBoolean("m", b.maintained());
            bt.putBoolean("s", b.requiresSealConfirm());
            if (!b.targetRacks().isEmpty()) bt.putIntArray("r", toIntArray(b.targetRacks()));
            pB.add(bt);
        }
        root.put("pB", pB);

        // standard indications
        var ind = d.indications();
        var sI = new CompoundTag();
        var indSigs = new ListTag();
        for (var s : ind.signals()) {
            var st = new CompoundTag();
            st.putInt("a", pool.str(s.area()));
            st.putInt("id", pool.str(s.signalId()));
            st.putInt("n", pool.str(s.name()));
            if (!s.lampFeedbackPages().isEmpty()) {
                var lArr = new int[s.lampFeedbackPages().size() * 2];
                int li = 0;
                for (var e : s.lampFeedbackPages().entrySet()) {
                    lArr[li++] = pool.str(e.getKey());
                    lArr[li++] = pool.page(e.getValue());
                }
                st.putIntArray("l", lArr);
            }
            if (s.validPage() != null) st.putInt("v", pool.page(s.validPage()));
            if (s.openPage() != null) st.putInt("o", pool.page(s.openPage()));
            indSigs.add(st);
        }
        sI.put("sig", indSigs);
        var indSecs = new ListTag();
        for (var s : ind.sections()) {
            var st = new CompoundTag();
            st.putInt("a", pool.str(s.area()));
            st.putInt("id", pool.str(s.sectionId()));
            st.putInt("n", pool.str(s.name()));
            if (s.occupiedPage() != null) st.putInt("oc", pool.page(s.occupiedPage()));
            if (s.validPage() != null) st.putInt("v", pool.page(s.validPage()));
            if (s.lockedPage() != null) st.putInt("lk", pool.page(s.lockedPage()));
            if (s.unlockingPage() != null) st.putInt("ul", pool.page(s.unlockingPage()));
            indSecs.add(st);
        }
        sI.put("sec", indSecs);
        var indPts = new ListTag();
        for (var pt : ind.points()) {
            var ptTag = new CompoundTag();
            ptTag.putInt("a", pool.str(pt.area()));
            ptTag.putInt("id", pool.str(pt.forkId()));
            ptTag.putInt("n", pool.str(pt.name()));
            if (!pt.groupForks().isEmpty()) {
                var gArr = new int[pt.groupForks().size()];
                int gi = 0;
                for (String gf : pt.groupForks()) gArr[gi++] = pool.str(gf);
                ptTag.putIntArray("g", gArr);
            }
            if (pt.normalPage() != null) ptTag.putInt("nm", pool.page(pt.normalPage()));
            if (pt.reversePage() != null) ptTag.putInt("rv", pool.page(pt.reversePage()));
            if (pt.validPage() != null) ptTag.putInt("v", pool.page(pt.validPage()));
            if (pt.singleLockedPage() != null)
                ptTag.putInt("sl", pool.page(pt.singleLockedPage()));
            if (pt.sectionLockedPage() != null)
                ptTag.putInt("ql", pool.page(pt.sectionLockedPage()));
            indPts.add(ptTag);
        }
        sI.put("pt", indPts);
        var indBlks = new ListTag();
        for (var b : ind.blocks()) {
            var bt = new CompoundTag();
            bt.putInt("a", pool.str(b.area()));
            bt.putInt("id", pool.str(b.gateId()));
            bt.putInt("n", pool.str(b.name()));
            if (!b.lampPages().isEmpty()) {
                var lArr = new int[b.lampPages().size() * 2];
                int li = 0;
                for (var e : b.lampPages().entrySet()) {
                    lArr[li++] = pool.str(e.getKey());
                    lArr[li++] = pool.page(e.getValue());
                }
                bt.putIntArray("l", lArr);
            }
            if (b.bellPage() != null) bt.putInt("b", pool.page(b.bellPage()));
            if (b.axleHealthyPage() != null) bt.putInt("ah", pool.page(b.axleHealthyPage()));
            if (b.axleClearPage() != null) bt.putInt("ac", pool.page(b.axleClearPage()));
            if (b.axleOccupiedPage() != null) bt.putInt("ao", pool.page(b.axleOccupiedPage()));
            indBlks.add(bt);
        }
        sI.put("blk", indBlks);
        var indZones = new ListTag();
        for (var z : ind.zones()) {
            var zt = new CompoundTag();
            zt.putInt("a", pool.str(z.area()));
            if (!z.forkIds().isEmpty()) {
                var fArr = new int[z.forkIds().size()];
                int fi = 0;
                for (String fk : z.forkIds()) fArr[fi++] = pool.str(fk);
                zt.putIntArray("f", fArr);
            }
            zt.putInt("zone", pool.str(z.zoneId()));
            zt.putIntArray("signals", z.signals().stream().sorted().mapToInt(pool::str).toArray());
            zt.putIntArray("tracks", z.tracks().stream().sorted().mapToInt(pool::str).toArray());
            zt.putInt("n", pool.str(z.name()));
            if (z.yzsjPage() != null) zt.putInt("yz", pool.page(z.yzsjPage()));
            if (z.alarmPage() != null) zt.putInt("al", pool.page(z.alarmPage()));
            if (z.timer3mPage() != null) zt.putInt("t3m", pool.page(z.timer3mPage()));
            if (z.timer30sPage() != null) zt.putInt("t30", pool.page(z.timer30sPage()));
            indZones.add(zt);
        }
        sI.put("zn", indZones);
        root.put("sI", sI);

        root.put("sites", RailwayNbt.fields(JSON, d.sites(), SITE_MAP_TYPE));
        root.put("pe", RailwayNbt.fields(JSON, d.panelElements(), PANEL_ELEMENT_MAP_TYPE));
        root.put("pn", RailwayNbt.fields(JSON, d.panels(), PANEL_LIST_TYPE));

        // Intern tables last (after every string/page/source has been interned!)
        root.put("S", pool.freezeStrings());
        root.putIntArray("P", pool.freezePages());
        root.putIntArray("Src", pool.freezeSources());
        return root;
    }

    private static RelayPlan.Definition decodeDefinitionTag(CompoundTag root) {
        var sList = root.getList("S", Tag.TAG_STRING);
        var strs = new String[sList.size()];
        for (int i = 0; i < strs.length; i++) strs[i] = sList.getString(i);

        int[] pArr = root.getIntArray("P");
        var pages = new Page[pArr.length / 2];
        for (int i = 0; i < pages.length; i++) {
            pages[i] = new Page(getStr(strs, pArr[i * 2]), getStr(strs, pArr[i * 2 + 1]));
        }

        int[] srcArr = root.getIntArray("Src");
        var srcs = new CircuitNetwork.Source[srcArr.length / 3];
        for (int i = 0; i < srcs.length; i++) {
            srcs[i] =
                    new CircuitNetwork.Source(
                            getStr(strs, srcArr[i * 3]),
                            getStr(strs, srcArr[i * 3 + 1]),
                            srcArr[i * 3 + 2]);
        }

        int racks = root.getInt("R");

        var rO = root.getIntArray("rO");
        var rackOf = new LinkedHashMap<String, Integer>(rO.length + 1);
        for (int i = 0; i + 1 < rO.length; i += 2) {
            rackOf.put(getStr(strs, rO[i]), rO[i + 1]);
        }

        var sk = root.getIntArray("sk");
        var sockets = new ArrayList<Socket>(sk.length / 7);
        for (int i = 0; i * 7 + 6 < sk.length; i++) {
            int o = i * 7;
            sockets.add(
                    new Socket(
                            i,
                            pages[sk[o]],
                            getStr(strs, sk[o + 1]),
                            RelayPlan.Type.valueOf(strs[sk[o + 2]]),
                            sk[o + 3],
                            sk[o + 4],
                            sk[o + 5],
                            sk[o + 6]));
        }

        var coils = decodeWindings(root.getList("co", Tag.TAG_COMPOUND), strs, pages);
        var outputs = decodeWindings(root.getList("ou", Tag.TAG_COMPOUND), strs, pages);

        var lgKeys = root.getIntArray("lgK");
        var lgBytes = root.getByteArray("lgE");
        var logic = new LinkedHashMap<Page, Expr>(lgKeys.length * 2 + 1);
        int[] pos = {0};
        for (int lgKey : lgKeys) {
            logic.put(pages[lgKey], readExpr(lgBytes, pos, strs, pages));
        }

        var spKeys = root.getIntArray("spK");
        var spBytes = root.getByteArray("spE");
        var supply = new LinkedHashMap<CircuitNetwork.Source, Expr>(spKeys.length * 2 + 1);
        pos[0] = 0;
        for (int spKey : spKeys) {
            supply.put(srcs[spKey], readExpr(spBytes, pos, strs, pages));
        }

        var ct = root.getIntArray("ct");
        var counts = new LinkedHashMap<Page, Integer>(ct.length + 1);
        for (int i = 0; i + 1 < ct.length; i += 2) counts.put(pages[ct[i]], ct[i + 1]);

        var us = root.getIntArray("us");
        var uses = new LinkedHashMap<Page, Set<Page>>();
        int i = 0;
        while (i < us.length) {
            Page key = pages[us[i++]];
            int n = us[i++];
            var set = new LinkedHashSet<Page>(n * 2 + 1);
            for (int j = 0; j < n; j++) set.add(pages[us[i++]]);
            uses.put(key, set);
        }

        require(root.contains("nw", Tag.TAG_COMPOUND), "network");
        var nw = root.getCompound("nw");
        var eArr = nw.getIntArray("e");
        var edges = new LinkedHashMap<Page, List<CircuitNetwork.Path>>();
        i = 0;
        while (i < eArr.length) {
            Page from = pages[eArr[i++]];
            int n = eArr[i++];
            var paths = new ArrayList<CircuitNetwork.Path>(n);
            for (int j = 0; j < n; j++) {
                Page to = pages[eArr[i++]];
                int ctrl = eArr[i++];
                boolean inv = eArr[i++] != 0;
                paths.add(new CircuitNetwork.Path(to, ctrl < 0 ? null : srcs[ctrl], inv));
            }
            edges.put(from, paths);
        }
        var fArr = nw.getIntArray("f");
        var feeds = new LinkedHashMap<Page, List<CircuitNetwork.Source>>();
        i = 0;
        while (i < fArr.length) {
            Page at = pages[fArr[i++]];
            int n = fArr[i++];
            var fList = new ArrayList<CircuitNetwork.Source>(n);
            for (int j = 0; j < n; j++) fList.add(srcs[fArr[i++]]);
            feeds.put(at, fList);
        }
        var network = new CircuitNetwork.Topology(edges, feeds);

        var tm = root.getIntArray("tm");
        var terminals = new ArrayList<String>(tm.length);
        for (int ti : tm) terminals.add(getStr(strs, ti));

        var dp = root.getList("dp", Tag.TAG_COMPOUND);
        var departures = new LinkedHashMap<String, DepartureDisplay>();
        for (int j = 0; j < dp.size(); j++) {
            var dt = dp.getCompound(j);
            var owner = getStr(strs, dt.getInt("o"));
            var ind = new ArrayList<Page>();
            for (int pi : dt.getIntArray("i")) ind.add(pages[pi]);
            var exArr = dt.getIntArray("x");
            var exits = new LinkedHashMap<Page, String>();
            for (int k = 0; k + 1 < exArr.length; k += 2) {
                exits.put(pages[exArr[k]], getStr(strs, exArr[k + 1]));
            }
            departures.put(owner, new DepartureDisplay(ind, exits, dt.getInt("d")));
        }

        var inArr = root.getIntArray("in");
        var indicators = new LinkedHashMap<String, List<Page>>();
        i = 0;
        while (i < inArr.length) {
            String owner = getStr(strs, inArr[i++]);
            int n = inArr[i++];
            var list = new ArrayList<Page>(n);
            for (int j = 0; j < n; j++) list.add(pages[inArr[i++]]);
            indicators.put(owner, list);
        }

        var scPoolList = root.getList("scP", Tag.TAG_COMPOUND);
        var scPool = new ObjectSchema[scPoolList.size()];
        for (int j = 0; j < scPool.length; j++) {
            scPool[j] = decodeSchema(scPoolList.getCompound(j), strs);
        }
        var scArr = root.getIntArray("sc");
        var schemas = new LinkedHashMap<String, ObjectSchema>(scArr.length + 1);
        for (int j = 0; j + 1 < scArr.length; j += 2) {
            schemas.put(getStr(strs, scArr[j]), scPool[scArr[j + 1]]);
        }

        var recipients = decodeStringListMap(root.getIntArray("rc"), strs);

        var shList = root.getList("sh", Tag.TAG_COMPOUND);
        var sheets = new ArrayList<RelayPlan.Sheet>(shList.size());
        for (int j = 0; j < shList.size(); j++) {
            var st = shList.getCompound(j);
            sheets.add(
                    new RelayPlan.Sheet(
                            st.hasUUID("id") ? st.getUUID("id") : null,
                            st.hasUUID("st") ? st.getUUID("st") : null,
                            getStr(strs, st.getInt("n"))));
        }

        var names = decodeStringPairs(root.getIntArray("nm"), strs);
        var ttArr = root.getIntArray("tt");
        var titles = new LinkedHashMap<Page, String>(ttArr.length + 1);
        for (int j = 0; j + 1 < ttArr.length; j += 2) {
            titles.put(pages[ttArr[j]], getStr(strs, ttArr[j + 1]));
        }
        var codes = decodeStringPairs(root.getIntArray("cd"), strs);
        var hosts = decodeStringPairs(root.getIntArray("hs"), strs);

        var eRList = root.getList("eR", Tag.TAG_COMPOUND);
        var externalReads = new LinkedHashMap<Page, ExternalRead>();
        for (int j = 0; j < eRList.size(); j++) {
            var rt = eRList.getCompound(j);
            externalReads.put(
                    pages[rt.getInt("k")],
                    new ExternalRead(
                            pages[rt.getInt("p")],
                            decodeChannel(rt.getCompound("c"), strs),
                            rt.getBoolean("a"),
                            rt.getBoolean("i"),
                            rt.getBoolean("l")));
        }

        var eWList = root.getList("eW", Tag.TAG_COMPOUND);
        var externalWrites = new ArrayList<ExternalWrite>(eWList.size());
        for (int j = 0; j < eWList.size(); j++) {
            var wt = eWList.getCompound(j);
            byte[] eb = wt.getByteArray("e");
            int[] ep = {0};
            externalWrites.add(
                    new ExternalWrite(
                            decodeChannel(wt.getCompound("c"), strs),
                            getStr(strs, wt.getInt("s")),
                            getStr(strs, wt.getInt("t")),
                            readExpr(eb, ep, strs, pages)));
        }

        var lineLinks = new ArrayList<LinePorts.Link>();
        for (var element : root.getList("Lines", Tag.TAG_COMPOUND)) {
            var tag = (CompoundTag) element;
            var link = new LinePorts.Link(tag.getString("Dim"), tag.getUUID("A"), tag.getUUID("B"),
                    tag.getInt("AB"), tag.getInt("BA"));
            require(!link.dimension().isBlank() && !link.a().equals(link.b())
                    && link.forward() > 0 && link.reverse() >= 0, "interval boundaries");
            lineLinks.add(link);
        }
        var aBList = root.getList("aB", Tag.TAG_COMPOUND);
        var axleBindings = new ArrayList<AxleBinding>(aBList.size());
        for (int j = 0; j < aBList.size(); j++) {
            var at = aBList.getCompound(j);
            axleBindings.add(
                    new AxleBinding(
                            decodeChannel(at.getCompound("c"), strs),
                            getStr(strs, at.getInt("d")),
                            at.getBoolean("p"),
                            pages[at.getInt("hP")],
                            pages[at.getInt("cP")],
                            pages[at.getInt("oP")],
                            at.hasUUID("hI") ? at.getUUID("hI") : null,
                            pages[at.getInt("rP")]));
        }

        var pBList = root.getList("pB", Tag.TAG_COMPOUND);
        var portBindings = new ArrayList<StandardPorts.PortBindingDescriptor>(pBList.size());
        for (int j = 0; j < pBList.size(); j++) {
            var bt = pBList.getCompound(j);
            var forks = new LinkedHashSet<String>();
            if (bt.contains("f"))
                for (int fi : bt.getIntArray("f")) forks.add(getStr(strs, fi));
            var racksList = new ArrayList<Integer>();
            if (bt.contains("r")) for (int ri : bt.getIntArray("r")) racksList.add(ri);
            portBindings.add(
                    new StandardPorts.PortBindingDescriptor(
                            getStr(strs, bt.getInt("k")),
                            StandardPorts.StandardPortId.decode(getStr(strs, bt.getInt("p"))),
                            forks,
                            bt.getBoolean("m"),
                            bt.getBoolean("s"),
                            racksList));
        }

        var sI = root.getCompound("sI");
        var sigList = sI.getList("sig", Tag.TAG_COMPOUND);
        var indSigs = new ArrayList<StationTelemetry.SignalIndication>(sigList.size());
        for (int j = 0; j < sigList.size(); j++) {
            var st = sigList.getCompound(j);
            var lamps = new LinkedHashMap<String, Page>();
            if (st.contains("l")) {
                int[] lArr = st.getIntArray("l");
                for (int li = 0; li + 1 < lArr.length; li += 2)
                    lamps.put(getStr(strs, lArr[li]), pages[lArr[li + 1]]);
            }
            indSigs.add(
                    new StationTelemetry.SignalIndication(
                            getStr(strs, st.getInt("a")),
                            getStr(strs, st.getInt("id")),
                            getStr(strs, st.getInt("n")),
                            lamps,
                            st.contains("v") ? pages[st.getInt("v")] : null,
                            st.contains("o") ? pages[st.getInt("o")] : null));
        }
        var secList = sI.getList("sec", Tag.TAG_COMPOUND);
        var indSecs = new ArrayList<StationTelemetry.SectionIndication>(secList.size());
        for (int j = 0; j < secList.size(); j++) {
            var st = secList.getCompound(j);
            indSecs.add(
                    new StationTelemetry.SectionIndication(
                            getStr(strs, st.getInt("a")),
                            getStr(strs, st.getInt("id")),
                            getStr(strs, st.getInt("n")),
                            st.contains("oc") ? pages[st.getInt("oc")] : null,
                            st.contains("v") ? pages[st.getInt("v")] : null,
                            st.contains("lk") ? pages[st.getInt("lk")] : null,
                            st.contains("ul") ? pages[st.getInt("ul")] : null));
        }
        var ptList = sI.getList("pt", Tag.TAG_COMPOUND);
        var indPts = new ArrayList<StationTelemetry.PointIndication>(ptList.size());
        for (int j = 0; j < ptList.size(); j++) {
            var ptTag = ptList.getCompound(j);
            var gf = new LinkedHashSet<String>();
            if (ptTag.contains("g"))
                for (int gi : ptTag.getIntArray("g")) gf.add(getStr(strs, gi));
            indPts.add(
                    new StationTelemetry.PointIndication(
                            getStr(strs, ptTag.getInt("a")),
                            getStr(strs, ptTag.getInt("id")),
                            getStr(strs, ptTag.getInt("n")),
                            gf,
                            ptTag.contains("nm") ? pages[ptTag.getInt("nm")] : null,
                            ptTag.contains("rv") ? pages[ptTag.getInt("rv")] : null,
                            ptTag.contains("v") ? pages[ptTag.getInt("v")] : null,
                            ptTag.contains("sl") ? pages[ptTag.getInt("sl")] : null,
                            ptTag.contains("ql") ? pages[ptTag.getInt("ql")] : null));
        }
        var blkList = sI.getList("blk", Tag.TAG_COMPOUND);
        var indBlks = new ArrayList<StationTelemetry.BlockIndication>(blkList.size());
        for (int j = 0; j < blkList.size(); j++) {
            var bt = blkList.getCompound(j);
            var lamps = new LinkedHashMap<String, Page>();
            if (bt.contains("l")) {
                int[] lArr = bt.getIntArray("l");
                for (int li = 0; li + 1 < lArr.length; li += 2)
                    lamps.put(getStr(strs, lArr[li]), pages[lArr[li + 1]]);
            }
            indBlks.add(
                    new StationTelemetry.BlockIndication(
                            getStr(strs, bt.getInt("a")),
                            getStr(strs, bt.getInt("id")),
                            getStr(strs, bt.getInt("n")),
                            lamps,
                            bt.contains("b") ? pages[bt.getInt("b")] : null,
                            bt.contains("ah") ? pages[bt.getInt("ah")] : null,
                            bt.contains("ac") ? pages[bt.getInt("ac")] : null,
                            bt.contains("ao") ? pages[bt.getInt("ao")] : null));
        }
        var znList = sI.getList("zn", Tag.TAG_COMPOUND);
        var indZones = new ArrayList<StationTelemetry.ZoneIndication>(znList.size());
        for (int j = 0; j < znList.size(); j++) {
            var zt = znList.getCompound(j);
            var forks = new LinkedHashSet<String>();
            if (zt.contains("f"))
                for (int fi : zt.getIntArray("f")) forks.add(getStr(strs, fi));
            indZones.add(
                    new StationTelemetry.ZoneIndication(
                            getStr(strs, zt.getInt("a")),
                            forks,
                            getStr(strs, zt.getInt("zone")),
                            Arrays.stream(zt.getIntArray("signals")).mapToObj(idx -> getStr(strs, idx)).collect(java.util.stream.Collectors.toSet()),
                            Arrays.stream(zt.getIntArray("tracks")).mapToObj(idx -> getStr(strs, idx)).collect(java.util.stream.Collectors.toSet()),
                            getStr(strs, zt.getInt("n")),
                            zt.contains("yz") ? pages[zt.getInt("yz")] : null,
                            zt.contains("al") ? pages[zt.getInt("al")] : null,
                            zt.contains("t3m") ? pages[zt.getInt("t3m")] : null,
                            zt.contains("t30") ? pages[zt.getInt("t30")] : null));
        }
        var indications =
                new StationTelemetry.StandardIndications(
                        indSigs, indSecs, indPts, indBlks, indZones);

        Map<String, Site> sites = RailwayNbt.model(JSON, root.get("sites"), SITE_MAP_TYPE);
        Map<String, Td5Layout.Element> panelElements = RailwayNbt.model(JSON, root.get("pe"), PANEL_ELEMENT_MAP_TYPE);
        List<Td5Layout> panels = RailwayNbt.model(JSON, root.get("pn"), PANEL_LIST_TYPE);

        return new RelayPlan.Definition(
                coils,
                outputs,
                logic,
                supply,
                counts,
                uses,
                sockets,
                terminals,
                departures,
                indicators,
                rackOf,
                panels,
                racks,
                network,
                sites,
                schemas,
                recipients,
                panelElements,
                sheets,
                names,
                titles,
                codes,
                hosts,
                externalReads,
                externalWrites,
                lineLinks,
                axleBindings,
                portBindings,
                indications);
    }

    private static void require(boolean valid, String field) {
        if (!valid) throw new IllegalArgumentException("Invalid compiled " + field);
    }

    private static void validate(RelayPlan.Definition d) {
        require(
                d.racks() >= 1 && d.racks() <= 100000 && d.sockets().size() <= 100000,
                "installation size");
        for (var map :
                List.of(
                        d.coils(),
                        d.outputs(),
                        d.logic(),
                        d.supply(),
                        d.counts(),
                        d.uses(),
                        d.departures(),
                        d.indicators(),
                        d.rackOf(),
                        d.sites(),
                        d.schemas(),
                        d.recipients(),
                        d.panelElements(),
                        d.names(),
                        d.titles(),
                        d.codes(),
                        d.hosts(),
                        d.externalReads()))
            for (var entry : map.entrySet()) {
                Objects.requireNonNull(entry.getKey());
                Objects.requireNonNull(entry.getValue());
            }
        Objects.requireNonNull(d.externalWrites(), "externalWrites");
        Objects.requireNonNull(d.axleBindings(), "axleBindings");
        Objects.requireNonNull(d.portBindings(), "portBindings");
        Objects.requireNonNull(d.indications(), "indications");
        require(d.schemas().keySet().equals(d.sites().keySet()), "object schemas");
        d.sites()
                .forEach(
                        (id, site) -> {
                            require(
                                    id.equals(site.device().id()) && site.device().kind() != null,
                                    "site identity");
                            Objects.requireNonNull(site.ends());
                        });
        d.rackOf()
                .forEach(
                        (owner, rack) ->
                                require(
                                        d.sites().containsKey(owner)
                                                && rack >= 0
                                                && rack < d.racks(),
                                        "rack reference"));
        var addresses = new HashSet<String>();
        var copies = new HashMap<InterlockingProject.Page, Integer>();
        for (int i = 0; i < d.sockets().size(); i++) {
            var socket = d.sockets().get(i);
            require(
                    socket.index() == i
                            && socket.rack() >= 0
                            && socket.rack() < d.racks()
                            && socket.layer() >= 1
                            && socket.layer() <= RelayPlan.LAYERS
                            && socket.hole() >= 1
                            && socket.hole() <= RelayPlan.HOLES
                            && socket.type() != null
                            && socket.label() != null
                            && addresses.add(
                                    socket.rack() + "/" + socket.layer() + "/" + socket.hole())
                            && d.coils().containsKey(socket.page())
                            && Objects.equals(d.rackOf().get(socket.page().owner()), socket.rack())
                            && socket.copy() == copies.getOrDefault(socket.page(), 0),
                    "socket address or copy");
            copies.merge(socket.page(), 1, Integer::sum);
        }
        require(copies.keySet().equals(d.coils().keySet()), "coil sockets");
        d.counts()
                .forEach(
                        (page, count) ->
                                require(
                                        d.coils().containsKey(page) && count >= 0,
                                        "contact count"));
        d.uses()
                .forEach(
                        (page, uses) -> {
                            require(d.coils().containsKey(page), "contact source");
                            uses.forEach(use -> page(d, use));
                        });
        require(
                Collections.disjoint(d.coils().keySet(), d.outputs().keySet())
                        && Collections.disjoint(d.coils().keySet(), d.logic().keySet())
                        && Collections.disjoint(d.outputs().keySet(), d.logic().keySet())
                        && Collections.disjoint(d.externalReads().keySet(), d.coils().keySet())
                        && Collections.disjoint(d.externalReads().keySet(), d.outputs().keySet())
                        && Collections.disjoint(d.externalReads().keySet(), d.logic().keySet()),
                "page definitions");
        d.externalReads()
                .forEach(
                        (key, read) -> {
                            page(d, key);
                            require(key.equals(read.page()), "external read identity");
                            channel(read.channel());
                            if (read.channel().local() != null) {
                                var local = read.channel().local();
                                if (local.port().isLineSide()) lineTerminal(d, read.channel());
                                else terminal(d, read.channel());
                                require(
                                        read.requireLinked()
                                                && local.direction() == ChannelKey.Direction.RX,
                                        "terminal RX");
                            }
                        });
        for (var write : d.externalWrites()) {
            Objects.requireNonNull(write, "external write");
            channel(write.channel());
            if (write.channel().local() != null) {
                var local = write.channel().local();
                if (local.port().isLineSide()) {
                    lineTerminal(d, write.channel());
                    var dev = write.terminalDevice();
                    String tid = local.terminalId().toString();
                    var device = d.sites().get(dev);
                    boolean okDevice = LinePorts.intervalOutput(local.port())
                            ? device != null && d.terminals().contains(dev)
                                    && device.device().kind() == (LinePorts.occupancy(local.port())
                                            ? cn.kycraft.kuayue.interlocking.plan.InterlockingPlan.Kind.TRACK
                                            : cn.kycraft.kuayue.interlocking.plan.InterlockingPlan.Kind.SIGNAL)
                            : tid.equals(dev) && d.terminals().contains(tid);
                    require(
                            local.direction() == ChannelKey.Direction.TX && okDevice,
                            "line-side terminal TX");
                } else {
                    terminal(d, write.channel());
                    require(
                            local.direction() == ChannelKey.Direction.TX
                                    && local.terminalId().toString().equals(write.terminalDevice()),
                            "terminal TX");
                }
            }
            require(
                    write.sourceOwner() != null && d.sites().containsKey(write.sourceOwner()),
                    "external write source");
            require(
                    write.terminalDevice() != null
                            && (write.terminalDevice().isEmpty()
                                    || d.sites().containsKey(write.terminalDevice())),
                    "external write terminal");
            expression(d, write.expr());
        }
        for (var axle : d.axleBindings()) {
            Objects.requireNonNull(axle, "axle binding");
            channel(axle.channel());
            require(
                    axle.deviceId() != null && d.sites().containsKey(axle.deviceId()),
                    "axle device");
            page(d, axle.healthyPage());
            page(d, axle.clearPage());
            page(d, axle.occupiedPage());
            var port = axle.channel().local();
            require(
                    port != null
                            && port.port() == ChannelKey.Port.AXLE
                            && port.terminalId().toString().equals(axle.deviceId())
                            && d.sites().get(axle.deviceId()).device().kind()
                                    == cn.kycraft.kuayue.interlocking.plan.InterlockingPlan.Kind
                                            .TERMINAL,
                    "axle terminal");
            var local = terminal(d, axle.channel());
            var wiring = local.gate().terminal();
            require(
                    local.profile().axle()
                            && wiring.head() != null
                            && wiring.head().id().equals(axle.headId())
                            && wiring.intoPositive() == axle.intoIntervalPositive(),
                    "axle head");
            require(
                    axle.healthyPage().member().equals("#axleHealthy")
                            && axle.clearPage().member().equals("#axleClear")
                            && axle.occupiedPage().member().equals("#axleOccupied")
                            && axle.resetCmdPage().member().equals("@RST_CMD")
                            && List.of(axle.clearPage(), axle.occupiedPage(), axle.resetCmdPage())
                                    .stream()
                                    .allMatch(x -> x.owner().equals(axle.healthyPage().owner())),
                    "axle inputs");
            page(d, axle.resetCmdPage());
        }
        d.coils().forEach((key, winding) -> winding(d, key, winding, true));
        d.outputs().forEach((key, winding) -> winding(d, key, winding, false));
        d.logic()
                .forEach(
                        (key, expr) -> {
                            page(d, key);
                            expression(d, expr);
                        });
        d.supply()
                .forEach(
                        (source, expr) -> {
                            source(d, source);
                            expression(d, expr);
                        });
        var edges = d.network().edges();
        edges.forEach(
                (from, paths) -> {
                    page(d, from);
                    for (var path : paths) {
                        require(edges.containsKey(path.to()), "network endpoint");
                        if (path.control() != null)
                            require(d.supply().containsKey(path.control()), "contact control");
                    }
                });
        d.network()
                .feeds()
                .forEach(
                        (at, sources) -> {
                            require(edges.containsKey(at), "feed endpoint");
                            sources.forEach(
                                    source ->
                                            require(d.supply().containsKey(source), "feed source"));
                        });
        var terminalIds = new HashSet<String>();
        for (var id : d.terminals())
            require(d.sites().containsKey(id) && terminalIds.add(id), "terminal identity");
        d.recipients()
                .forEach(
                        (id, recipients) -> {
                            require(d.sites().containsKey(id), "recipient owner");
                            recipients.forEach(
                                    target ->
                                            require(
                                                    d.sites().containsKey(target),
                                                    "recipient target"));
                        });
        d.indicators()
                .forEach(
                        (id, pages) -> {
                            require(d.sites().containsKey(id), "indicator owner");
                            pages.forEach(page -> page(d, page));
                        });
        d.departures()
                .forEach(
                        (id, display) -> {
                            require(
                                    d.sites().containsKey(id)
                                            && display.directions() >= 0
                                            && display.directions() <= 7,
                                    "departure display");
                            display.indicated()
                                    .forEach(
                                            page ->
                                                    require(
                                                            display.exits().containsKey(page),
                                                            "departure direction"));
                            display.exits()
                                    .forEach(
                                            (page, target) -> {
                                                page(d, page);
                                                require(
                                                        d.sites().containsKey(target),
                                                        "departure target");
                                            });
                        });
        d.panelElements()
                .forEach(
                        (id, element) ->
                                require(
                                        d.sites().containsKey(id)
                                                && element.role() != null
                                                && element.name() != null,
                                        "panel element"));
        for (var panel : d.panels()) {
            require(panel.columns() > 0 && panel.rows() > 0, "panel dimensions");
            panel.elements()
                    .forEach(
                            (id, element) ->
                                    require(
                                            element.equals(d.panelElements().get(id)),
                                            "panel binding"));
        }
        var sheetIds = new HashSet<UUID>();
        for (var sheet : d.sheets())
            require(
                    sheet.id() != null && sheet.name() != null && sheetIds.add(sheet.id()),
                    "sheet identity");
        for (var binding : d.portBindings()) {
            Objects.requireNonNull(binding, "port binding");
            require(
                    d.panelElements().containsKey(binding.elementKey())
                            && d.sites().containsKey(binding.elementKey()),
                    "port binding element");
            for (String fork : binding.memberForks())
                require(d.sites().containsKey(fork), "port binding fork");
            for (int rack : binding.targetRacks())
                require(rack >= 0 && rack < d.racks(), "port binding rack");
        }
        for (var pg : RelayCompiler.indicationPages(d.indications())) page(d, pg);
    }

    static RelayPlan.Site lineTerminal(RelayPlan.Definition d, ChannelKey channel) {
        var id = channel.local().terminalId();
        return d.sites().values().stream()
                .filter(
                        s ->
                                s.gate() != null
                                        && s.gate().entry()
                                        && (s.gate().terminal() == null
                                                ? s.gate().cutId().equals(id)
                                                : s.gate().terminal().id().equals(id)))
                .findFirst()
                .orElseThrow(
                        () -> new IllegalArgumentException("Invalid compiled line-side terminal"));
    }

    static RelayPlan.Site terminal(RelayPlan.Definition d, ChannelKey channel) {
        var id = channel.local().terminalId();
        var site =
                d.sites().values().stream()
                        .filter(
                                s ->
                                        s.gate() != null
                                                && s.gate().terminal() != null
                                                && s.gate().terminal().id().equals(id))
                        .findFirst()
                        .orElseThrow();
        require(
                site.profile() != null
                        && site.profile().problem().isEmpty()
                        && site.profile().outside()
                        && d.terminals().contains(id.toString()),
                "terminal profile");
        return site;
    }

    private static void channel(ChannelKey channel) {
        if (channel != null && channel.local() != null) return;
        require(
                channel != null
                        && channel.dimension() != null
                        && !channel.dimension().isBlank()
                        && channel.boundary() != null
                        && !channel.boundary().isBlank()
                        && channel.slot() != null
                        && !channel.slot().isBlank(),
                "external channel");
    }

    private static void page(RelayPlan.Definition d, InterlockingProject.Page page) {
        require(
                page != null
                        && d.sites().containsKey(page.owner())
                        && page.member() != null
                        && !page.member().isEmpty(),
                "page reference");
    }

    private static void source(RelayPlan.Definition d, CircuitNetwork.Source source) {
        require(
                source != null
                        && d.sites().containsKey(source.owner())
                        && source.circuit() != null
                        && !source.circuit().isEmpty()
                        && source.node() > 0,
                "digital source");
    }

    private static void winding(
            RelayPlan.Definition d,
            InterlockingProject.Page key,
            RelayPlan.Winding winding,
            boolean coil) {
        page(d, key);
        require(key.equals(winding.page()), "winding identity");
        var out = winding.out();
        var op = out.op();
        require(
                op != null
                        && out.conflict() != null
                        && out.setDelayTicks() >= 0
                        && out.resetDelayTicks() >= 0,
                "winding parameters");
        require(
                coil
                        ? op == LogicGraph.Op.STATE || op == LogicGraph.Op.RESULT
                        : op == LogicGraph.Op.POINTS || op.rules(),
                "winding operation");
        int rows = op.rules() ? out.rules().size() : op.inputs;
        require(winding.rows().size() == rows && out.labels().size() == rows, "winding inputs");
        if (op.rules()) {
            out.outputType();
            for (var rule : out.rules())
                require(
                        rule.key() != null && rule.band() != null && rule.code() != null,
                        "output rule");
        }
        winding.rows().forEach(expr -> expression(d, expr));
    }

    private static void expression(RelayPlan.Definition d, RelayPlan.Expr root) {
        var pending = new ArrayDeque<RelayPlan.Expr>();
        pending.add(Objects.requireNonNull(root));
        while (!pending.isEmpty()) {
            var expr = pending.removeLast();
            var op = expr.op();
            require(
                    op != null
                            && (op == LogicGraph.Op.READ
                                    || op == LogicGraph.Op.NOT
                                    || op == LogicGraph.Op.TRUE
                                    || op == LogicGraph.Op.FALSE
                                    || op.gate()),
                    "expression operation");
            require(expr.group() >= 0, "contact group");
            if (op == LogicGraph.Op.READ) {
                require(expr.parts().isEmpty(), "read expression");
                if (expr.ref() != null) page(d, expr.ref());
                if (expr.group() > 0)
                    require(
                            d.coils().containsKey(expr.ref())
                                    && expr.group() <= d.counts().getOrDefault(expr.ref(), 0),
                            "contact group reference");
            } else {
                require(expr.ref() == null && expr.group() == 0, "gate reference");
                require(
                        op == LogicGraph.Op.NOT
                                ? expr.parts().size() == 1
                                : op.gate() || expr.parts().isEmpty(),
                        "gate inputs");
            }
            pending.addAll(expr.parts());
        }
    }

    private static final class Shapes
            implements JsonSerializer<GraphType>, JsonDeserializer<GraphType> {
        public JsonElement serialize(GraphType value, Type type, JsonSerializationContext context) {
            var result = new JsonObject();
            if (value == GraphType.Scalar.BOOL) result.addProperty("kind", "boolean");
            else if (value instanceof GraphType.Enumeration choices) {
                result.addProperty("kind", "enumeration");
                result.addProperty("id", choices.id());
                result.add("choices", context.serialize(choices.choices()));
            } else if (value instanceof GraphType.Bundle bundle) {
                result.addProperty("kind", "bundle");
                var fields = new JsonObject();
                bundle.fields()
                        .forEach(
                                (key, field) ->
                                        fields.add(
                                                key, serialize(field, GraphType.class, context)));
                result.add("fields", fields);
            } else throw new JsonParseException("Unknown graph value shape");
            return result;
        }

        public GraphType deserialize(
                JsonElement value, Type type, JsonDeserializationContext context) {
            var root = value.getAsJsonObject();
            return switch (root.get("kind").getAsString()) {
                case "boolean" -> GraphType.Scalar.BOOL;
                case "enumeration" ->
                        new GraphType.Enumeration(
                                root.get("id").getAsString(),
                                root.getAsJsonArray("choices").asList().stream()
                                        .map(JsonElement::getAsString)
                                        .toList());
                case "bundle" -> {
                    var fields = new LinkedHashMap<String, GraphType>();
                    root.getAsJsonObject("fields")
                            .entrySet()
                            .forEach(
                                    e ->
                                            fields.put(
                                                    e.getKey(),
                                                    deserialize(
                                                            e.getValue(),
                                                            GraphType.class,
                                                            context)));
                    yield new GraphType.Bundle(fields);
                }
                default -> throw new JsonParseException("Unknown graph value shape");
            };
        }
    }
}
