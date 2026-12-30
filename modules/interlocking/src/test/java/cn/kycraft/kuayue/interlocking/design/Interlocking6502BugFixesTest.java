package cn.kycraft.kuayue.interlocking.design;

import static cn.kycraft.kuayue.interlocking.design.InterlockingProject.Page;
import static cn.kycraft.kuayue.interlocking.design.LogicGraph.Value;
import static cn.kycraft.kuayue.interlocking.design.LogicGraph.Value.*;
import static cn.kycraft.kuayue.interlocking.design.StationDesign.*;
import static cn.kycraft.kuayue.interlocking.survey.SurveyRails.*;

import static org.junit.jupiter.api.Assertions.*;

import cn.kycraft.kuayue.interlocking.plan.InterlockingPlan;
import cn.kycraft.kuayue.interlocking.plan.Td5Layout;
import cn.kycraft.kuayue.interlocking.signal.SignalConfiguration;
import cn.kycraft.kuayue.interlocking.signal.SignalConfigurationCodec;
import cn.kycraft.kuayue.interlocking.survey.Station6502Test;
import cn.kycraft.kuayue.interlocking.survey.SurveyDocument;
import cn.kycraft.kuayue.interlocking.survey.SurveyDocumentCodec;

import net.minecraft.nbt.*;
import net.minecraft.world.phys.Vec3;

import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import java.util.*;

/**
 * Regressions for the 6502/64F bugs discovered by the 3-station end-to-end runner:
 * BUG-1 (2-aspect reverse exit), BUG-2 (shared straight edge across turnout),
 * BUG-3 (departure last throat section unlock via 3-point check), and TD5 64F sub-labels.
 */
class Interlocking6502BugFixesTest {
    private static final String DIM = "minecraft:overworld";
    private static final double Y = 64.0;
    private static final double Z_3G = -16.0;
    private static final double Z_IG = 0.0;
    private static final double Z_IIG = 12.0;
    private static final double Z_4G = 28.0;

    private static List<CombinationTemplate.Pack> standard;

    @BeforeAll
    static void loadStandard() throws Exception {
        standard = Station6502Test.standardPacks();
    }

    private record RailSpec(
            String edge, String a, String b, double lo, double hi, double x0, double z0, double x1, double z1) {
        Vec3 xyz(double at) {
            double t = hi == lo ? 0 : (at - lo) / (hi - lo);
            return new Vec3(x0 + (x1 - x0) * t, Y, z0 + (z1 - z0) * t);
        }

        CompoundTag pointTag(double at) {
            return pointNbt(edge, at, xyz(at));
        }

        CompoundTag toNbt() {
            var t = new CompoundTag();
            t.putString("E", edge);
            t.putString("A", a);
            t.putString("B", b);
            t.putDouble("L", lo);
            t.putDouble("H", hi);
            var shape = new ListTag();
            shape.add(vecNbt(new Vec3(x0, Y, z0)));
            shape.add(vecNbt(new Vec3(x1, Y, z1)));
            t.put("S", shape);
            return t;
        }
    }

    private static ListTag vecNbt(Vec3 v) {
        var t = new ListTag();
        t.add(DoubleTag.valueOf(v.x));
        t.add(DoubleTag.valueOf(v.y));
        t.add(DoubleTag.valueOf(v.z));
        return t;
    }

    private static CompoundTag pointNbt(String edge, double at, Vec3 xyz) {
        var t = new CompoundTag();
        t.putString("Edge", edge);
        t.putDouble("At", at);
        t.put("XYZ", vecNbt(xyz));
        return t;
    }

    private static CompoundTag legNbt(String edge, double from, double to) {
        var t = new CompoundTag();
        t.putString("Edge", edge);
        t.putDouble("From", from);
        t.putDouble("To", to);
        return t;
    }

    private static CompoundTag insulatorNbt(RailSpec r, double at) {
        var t = r.pointTag(at);
        t.putUUID("Id", UUID.randomUUID());
        return t;
    }

    private static CompoundTag gateNbt(
            RailSpec r,
            double at,
            boolean forward,
            SignalKind kind,
            UUID id,
            String number,
            SignalConfiguration cfg,
            String directionName) {
        var t = r.pointTag(at);
        t.putBoolean("Forward", forward);
        t.putString("Kind", kind.name());
        t.putUUID("Id", id);
        t.putString("Number", number);
        if (cfg != null) t.put("Installation", SignalConfigurationCodec.write(cfg));
        if (directionName != null) {
            var term = new CompoundTag();
            term.putUUID("Id", UUID.randomUUID());
            term.putUUID("Gate", id);
            term.putString("DirectionName", directionName);
            t.put("Terminal", term);
        }
        return t;
    }

    private static CompoundTag stockNbt(String name, RailSpec r, double lo, double hi) {
        var t = r.pointTag((lo + hi) / 2);
        t.putUUID("Id", UUID.randomUUID());
        t.putString("Name", name);
        var pins = new ListTag();
        pins.add(r.pointTag(lo));
        pins.add(r.pointTag(hi));
        t.put("Pins", pins);
        var path = new ListTag();
        path.add(legNbt(r.edge, lo, hi));
        t.put("Path", path);
        return t;
    }

    private static CompoundTag mileageNbt(RailSpec r, double at, long km) {
        var t = r.pointTag(at);
        t.putUUID("Id", UUID.randomUUID());
        t.putLong("Km", km);
        return t;
    }

    private static CompoundTag lineNbt(UUID id, String name) {
        var t = new CompoundTag();
        t.putUUID("Id", id);
        t.putString("Name", name);
        return t;
    }

    private static CompoundTag routeNbt(
            UUID lineId,
            String direction,
            RailSpec startRail,
            double startAt,
            long startKm,
            RailSpec endRail,
            double endAt,
            long endKm,
            ListTag path) {
        var t = new CompoundTag();
        t.putUUID("Id", UUID.randomUUID());
        t.putUUID("Line", lineId);
        t.putString("Direction", direction);
        t.putInt("Pass", 0);
        var s = startRail.pointTag(startAt);
        s.putUUID("Id", UUID.randomUUID());
        t.put("Start", s);
        var e = endRail.pointTag(endAt);
        e.putUUID("Id", UUID.randomUUID());
        t.put("End", e);
        t.put("Path", path);
        var marks = new ListTag();
        marks.add(mileageNbt(startRail, startAt, startKm));
        marks.add(mileageNbt(endRail, endAt, endKm));
        t.put("Mileage", marks);
        return t;
    }

    private static SignalConfiguration exitConfig(boolean autoFour) {
        if (autoFour) return SignalConfiguration.Preset.EXIT.configuration();
        return SignalConfiguration.Preset.EXIT.templates.get(3).layout();
    }

    private static void addPairTurn(Set<String> turns, RailSpec a, boolean aPlus, RailSpec b, boolean bPlus) {
        turns.add(a.edge + (aPlus ? "+" : "-") + ">" + b.edge + (bPlus ? "+" : "-"));
        turns.add(b.edge + (bPlus ? "-" : "+") + ">" + a.edge + (aPlus ? "-" : "+"));
    }

    private static void addForkTurns(
            Set<String> turns,
            RailSpec toe,
            boolean toeOutPlus,
            RailSpec normal,
            boolean normOutPlus,
            RailSpec reverse,
            boolean revOutPlus) {
        addPairTurn(turns, toe, !toeOutPlus, normal, normOutPlus);
        addPairTurn(turns, toe, !toeOutPlus, reverse, revOutPlus);
    }

    private static String coordKey(double x, double z) {
        return Math.round(x * 10) + "," + Math.round(z * 10);
    }

    private static Map<String, String> turnoutNumbersByCoord(double ox) {
        var map = new LinkedHashMap<String, String>();
        map.put(coordKey(ox + 30, Z_IG), "1");
        map.put(coordKey(ox + 50, Z_IIG), "3");
        map.put(coordKey(ox + 55, Z_IG), "5");
        map.put(coordKey(ox + 68, Z_IIG), "7");
        map.put(coordKey(ox + 225, Z_IG), "6");
        map.put(coordKey(ox + 212, Z_IIG), "8");
        map.put(coordKey(ox + 240, Z_IG), "2");
        map.put(coordKey(ox + 260, Z_IIG), "4");
        return map;
    }

    private static SurveyDocument doubleTrackStation(
            String code,
            String name,
            double ox,
            UUID downLine,
            UUID upLine,
            String westDir,
            String eastDir,
            boolean westIs64F,
            boolean eastIs64F,
            boolean twoAspectReverseExits,
            boolean shareEastStraightEdge) {
        String p = code.toLowerCase(Locale.ROOT) + "_";
        String nW1 = p + "w_ig", nW2 = p + "w_iig";
        String nT1 = p + "t1", nT3 = p + "t3", nT5 = p + "t5", nT7 = p + "t7";
        String nT6 = p + "t6", nT8 = p + "t8", nT2 = p + "t2", nT4 = p + "t4";
        String nE1 = p + "e_ig", nE2 = p + "e_iig";
        String n3W = p + "3g_w", n3E = p + "3g_e";
        String n4W = p + "4g_w", n4E = p + "4g_e";

        String wDownEdge = westIs64F ? "ab_down" : "west_down";
        String wUpEdge = westIs64F ? "ab_up" : "west_up";
        String eDownEdge = shareEastStraightEdge ? "shared_down" : eastIs64F ? "ab_down" : "east_down";
        String eUpEdge = shareEastStraightEdge ? "shared_up" : eastIs64F ? "ab_up" : "east_up";
        String ig62Edge = shareEastStraightEdge ? "shared_down" : p + "ig_62";
        String iig84Edge = shareEastStraightEdge ? "shared_up" : p + "iig_84";

        var igW = new RailSpec(wDownEdge, nW1, nT1, ox + 0, ox + 30, ox + 0, Z_IG, ox + 30, Z_IG);
        var ig15 = new RailSpec(p + "ig_15", nT1, nT5, ox + 30, ox + 55, ox + 30, Z_IG, ox + 55, Z_IG);
        var igM = new RailSpec(p + "ig_m", nT5, nT6, ox + 55, ox + 225, ox + 55, Z_IG, ox + 225, Z_IG);
        var ig62 = new RailSpec(ig62Edge, nT6, nT2, ox + 225, ox + 240, ox + 225, Z_IG, ox + 240, Z_IG);
        var igE = new RailSpec(eDownEdge, nT2, nE1, ox + 240, ox + 290, ox + 240, Z_IG, ox + 290, Z_IG);

        var iigW = new RailSpec(wUpEdge, nW2, nT3, ox + 0, ox + 50, ox + 0, Z_IIG, ox + 50, Z_IIG);
        var iig37 = new RailSpec(p + "iig_37", nT3, nT7, ox + 50, ox + 68, ox + 50, Z_IIG, ox + 68, Z_IIG);
        var iigM = new RailSpec(p + "iig_m", nT7, nT8, ox + 68, ox + 212, ox + 68, Z_IIG, ox + 212, Z_IIG);
        var iig84 = new RailSpec(iig84Edge, nT8, nT4, ox + 212, ox + 260, ox + 212, Z_IIG, ox + 260, Z_IIG);
        var iigE = new RailSpec(eUpEdge, nT4, nE2, ox + 260, ox + 290, ox + 260, Z_IIG, ox + 290, Z_IIG);

        double xLen = Math.hypot(20, 12);
        var xW = new RailSpec(p + "xw_13", nT1, nT3, 0, xLen, ox + 30, Z_IG, ox + 50, Z_IIG);
        var xE = new RailSpec(p + "xe_24", nT2, nT4, 0, xLen, ox + 240, Z_IG, ox + 260, Z_IIG);

        double sLen = Math.hypot(20, 16);
        var s3W = new RailSpec(p + "3g_w", nT5, n3W, 0, sLen, ox + 55, Z_IG, ox + 75, Z_3G);
        var s3M = new RailSpec(p + "3g_m", n3W, n3E, 0, 130, ox + 75, Z_3G, ox + 205, Z_3G);
        var s3E = new RailSpec(p + "3g_e", n3E, nT6, 0, sLen, ox + 205, Z_3G, ox + 225, Z_IG);
        var s4W = new RailSpec(p + "4g_w", nT7, n4W, 0, sLen, ox + 68, Z_IIG, ox + 88, Z_4G);
        var s4M = new RailSpec(p + "4g_m", n4W, n4E, 0, 104, ox + 88, Z_4G, ox + 192, Z_4G);
        var s4E = new RailSpec(p + "4g_e", n4E, nT8, 0, sLen, ox + 192, Z_4G, ox + 212, Z_IIG);

        var rails = new ListTag();
        for (var r : List.of(igW, ig15, igM, ig62, igE, iigW, iig37, iigM, iig84, iigE, xW, xE, s3W, s3M, s3E, s4W, s4M, s4E))
            rails.add(r.toNbt());

        var turns = new LinkedHashSet<String>();
        addForkTurns(turns, igW, false, ig15, true, xW, true);
        addForkTurns(turns, iig37, true, iigW, false, xW, false);
        addForkTurns(turns, ig15, false, igM, true, s3W, true);
        addForkTurns(turns, iig37, false, iigM, true, s4W, true);
        addForkTurns(turns, ig62, true, igM, false, s3E, false);
        addForkTurns(turns, iig84, true, iigM, false, s4E, false);
        addForkTurns(turns, ig62, false, igE, true, xE, true);
        addForkTurns(turns, iigE, true, iig84, false, xE, false);
        addPairTurn(turns, s3W, true, s3M, true);
        addPairTurn(turns, s3M, true, s3E, true);
        addPairTurn(turns, s4W, true, s4M, true);
        addPairTurn(turns, s4M, true, s4E, true);
        var turnList = new ListTag();
        for (var t : turns) turnList.add(StringTag.valueOf(t));

        var entryCfg = SignalConfiguration.Preset.ENTRY.configuration();
        var revCfg = exitConfig(!twoAspectReverseExits);
        double igLo = ox + 95, igHi = ox + 185;
        double s3Lo = 20, s3Hi = 110;
        double s4Lo = 7, s4Hi = 97;

        var gates = new ListTag();
        gates.add(gateNbt(igW, ox + 0, true, SignalKind.ENTRY, UUID.randomUUID(), "X" + code, entryCfg, westDir));
        gates.add(gateNbt(iigW, ox + 0, true, SignalKind.ENTRY, UUID.randomUUID(), "XF" + code, entryCfg, westDir));
        gates.add(gateNbt(igE, ox + 290, false, SignalKind.ENTRY, UUID.randomUUID(), "SF" + code, entryCfg, eastDir));
        gates.add(gateNbt(iigE, ox + 290, false, SignalKind.ENTRY, UUID.randomUUID(), "S" + code, entryCfg, eastDir));
        gates.add(gateNbt(igM, igLo, false, SignalKind.EXIT, UUID.randomUUID(), "XI" + code, revCfg, null));
        gates.add(gateNbt(igM, igHi, true, SignalKind.EXIT, UUID.randomUUID(), "SI" + code, exitConfig(!eastIs64F), null));
        gates.add(gateNbt(iigM, igLo, false, SignalKind.EXIT, UUID.randomUUID(), "XII" + code, exitConfig(!westIs64F), null));
        gates.add(gateNbt(iigM, igHi, true, SignalKind.EXIT, UUID.randomUUID(), "SII" + code, revCfg, null));
        gates.add(gateNbt(s3M, s3Lo, false, SignalKind.EXIT, UUID.randomUUID(), "X3" + code, revCfg, null));
        gates.add(gateNbt(s3M, s3Hi, true, SignalKind.EXIT, UUID.randomUUID(), "S3" + code, exitConfig(!eastIs64F), null));
        gates.add(gateNbt(s4M, s4Lo, false, SignalKind.EXIT, UUID.randomUUID(), "X4" + code, exitConfig(!westIs64F), null));
        gates.add(gateNbt(s4M, s4Hi, true, SignalKind.EXIT, UUID.randomUUID(), "S4" + code, revCfg, null));

        var ins = new ListTag();
        ins.add(insulatorNbt(igW, ox + 0));
        ins.add(insulatorNbt(iigW, ox + 0));
        ins.add(insulatorNbt(igE, ox + 290));
        ins.add(insulatorNbt(iigE, ox + 290));
        ins.add(insulatorNbt(ig15, ox + 42.5));
        ins.add(insulatorNbt(ig62, ox + 232.5));
        ins.add(insulatorNbt(iig37, ox + 59.0));
        ins.add(insulatorNbt(iig84, ox + 236.0));
        ins.add(insulatorNbt(xW, xLen / 2));
        ins.add(insulatorNbt(xE, xLen / 2));
        ins.add(insulatorNbt(igM, igLo));
        ins.add(insulatorNbt(igM, igHi));
        ins.add(insulatorNbt(iigM, igLo));
        ins.add(insulatorNbt(iigM, igHi));
        ins.add(insulatorNbt(s3M, s3Lo));
        ins.add(insulatorNbt(s3M, s3Hi));
        ins.add(insulatorNbt(s4M, s4Lo));
        ins.add(insulatorNbt(s4M, s4Hi));

        var map = new CompoundTag();
        map.put("Rails", rails);
        map.put("Gates", gates);
        map.put("Insulators", ins);
        map.put("Turns", turnList);

        var stocks = new ListTag();
        stocks.add(stockNbt("ⅠG", igM, igLo, igHi));
        stocks.add(stockNbt("ⅡG", iigM, igLo, igHi));
        stocks.add(stockNbt("3G", s3M, s3Lo, s3Hi));
        stocks.add(stockNbt("4G", s4M, s4Lo, s4Hi));

        var downPath = new ListTag();
        downPath.add(legNbt(igW.edge, ox + 0, ox + 30));
        downPath.add(legNbt(ig15.edge, ox + 30, ox + 55));
        downPath.add(legNbt(igM.edge, ox + 55, ox + 225));
        downPath.add(legNbt(ig62.edge, ox + 225, ox + 240));
        downPath.add(legNbt(igE.edge, ox + 240, ox + 290));
        var upPath = new ListTag();
        upPath.add(legNbt(iigE.edge, ox + 290, ox + 260));
        upPath.add(legNbt(iig84.edge, ox + 260, ox + 212));
        upPath.add(legNbt(iigM.edge, ox + 212, ox + 68));
        upPath.add(legNbt(iig37.edge, ox + 68, ox + 50));
        upPath.add(legNbt(iigW.edge, ox + 50, ox + 0));

        var visits = new ListTag();
        visits.add(routeNbt(downLine, "DOWN", igW, ox + 0, 10_000_000L + Math.round(ox * 1000), igE, ox + 290, 10_000_000L + Math.round((ox + 290) * 1000), downPath));
        visits.add(routeNbt(upLine, "UP", iigE, ox + 290, 10_000_000L + Math.round((ox + 290) * 1000), iigW, ox + 0, 10_000_000L + Math.round(ox * 1000), upPath));

        var lines = new ListTag();
        lines.add(lineNbt(downLine, "下行正线"));
        lines.add(lineNbt(upLine, "上行正线"));

        var doc = new CompoundTag();
        doc.putInt("SchemaVersion", SurveyDocumentCodec.VERSION);
        doc.putUUID("SheetId", UUID.randomUUID());
        doc.putUUID("StationId", UUID.randomUUID());
        doc.putString("Name", name);
        doc.putString("StationCode", code);
        doc.putString("Dimension", DIM);
        doc.put("Map", map);
        doc.put("Lines", lines);
        doc.put("Tracks", stocks);
        doc.put("Visits", visits);
        return SurveyDocumentCodec.decode(doc);
    }

    private static SurveyDocument intervalDoc(
            String downEdge,
            String upEdge,
            double xStart,
            double xEnd,
            UUID downLine,
            UUID upLine,
            SurveyDocument west,
            SurveyDocument east,
            String westCode,
            String eastCode) {
        return intervalDoc(downEdge, upEdge, xStart, xEnd, downLine, upLine, west, east, westCode, eastCode, false);
    }

    private static SurveyDocument intervalDoc(
            String downEdge, String upEdge, double xStart, double xEnd, UUID downLine,
            UUID upLine, SurveyDocument west, SurveyDocument east, String westCode,
            String eastCode, boolean split) {
        var down = new RailSpec(downEdge, downEdge + "_w", downEdge + "_e", xStart, xEnd, xStart, Z_IG, xEnd, Z_IG);
        var up = new RailSpec(upEdge, upEdge + "_w", upEdge + "_e", xStart, xEnd, xStart, Z_IIG, xEnd, Z_IIG);
        var rails = new ListTag();
        rails.add(down.toNbt());
        rails.add(up.toNbt());
        var entryCfg = SignalConfiguration.Preset.ENTRY.configuration();
        var gates = new ListTag();
        gates.add(gateNbt(down, xStart, false, SignalKind.ENTRY, gateId(west, "SF" + westCode), "SF" + westCode, entryCfg, null));
        gates.add(gateNbt(down, xEnd, true, SignalKind.ENTRY, gateId(east, "X" + eastCode), "X" + eastCode, entryCfg, null));
        gates.add(gateNbt(up, xStart, false, SignalKind.ENTRY, gateId(west, "S" + westCode), "S" + westCode, entryCfg, null));
        gates.add(gateNbt(up, xEnd, true, SignalKind.ENTRY, gateId(east, "XF" + eastCode), "XF" + eastCode, entryCfg, null));
        var ins = new ListTag();
        if (split) {
            ins.add(insulatorNbt(down, 440));
            ins.add(insulatorNbt(down, 620));
            gates.add(gateNbt(down, 620, true, SignalKind.BLOCK, UUID.randomUUID(), "620",
                    SignalConfiguration.Preset.PASSING.configuration(), null));
        }
        ins.add(insulatorNbt(down, xStart));
        ins.add(insulatorNbt(down, xEnd));
        ins.add(insulatorNbt(up, xStart));
        ins.add(insulatorNbt(up, xEnd));
        var map = new CompoundTag();
        map.put("Rails", rails);
        map.put("Gates", gates);
        map.put("Insulators", ins);
        map.put("Turns", new ListTag());

        var dp = new ListTag();
        dp.add(legNbt(downEdge, xStart, xEnd));
        var upPath = new ListTag();
        upPath.add(legNbt(upEdge, xEnd, xStart));
        var visits = new ListTag();
        visits.add(routeNbt(downLine, "DOWN", down, xStart, 10_290_000L, down, xEnd, 10_790_000L, dp));
        visits.add(routeNbt(upLine, "UP", up, xEnd, 10_790_000L, up, xStart, 10_290_000L, upPath));

        var lines = new ListTag();
        lines.add(lineNbt(downLine, "下行正线"));
        lines.add(lineNbt(upLine, "上行正线"));

        var doc = new CompoundTag();
        doc.putInt("SchemaVersion", SurveyDocumentCodec.VERSION);
        doc.putUUID("SheetId", UUID.randomUUID());
        doc.putString("Name", "区间");
        doc.putString("Dimension", DIM);
        doc.put("Map", map);
        doc.put("Lines", lines);
        doc.put("Visits", visits);
        var decoded = SurveyDocumentCodec.decode(doc);
        cn.kycraft.kuayue.interlocking.survey.CorridorFixtures.syncIntervalBoundary(
                decoded, west, "SF" + westCode);
        cn.kycraft.kuayue.interlocking.survey.CorridorFixtures.syncIntervalBoundary(
                decoded, east, "X" + eastCode);
        cn.kycraft.kuayue.interlocking.survey.CorridorFixtures.syncIntervalBoundary(
                decoded, west, "S" + westCode);
        cn.kycraft.kuayue.interlocking.survey.CorridorFixtures.syncIntervalBoundary(
                decoded, east, "XF" + eastCode);
        return decoded;
    }

    private static UUID gateId(SurveyDocument doc, String number) {
        return doc.map().gates.stream()
                .filter(g -> number.equals(g.number()))
                .findFirst()
                .orElseThrow()
                .id();
    }

    private static Profile f64Out() {
        return new Profile(LineLayout.DOUBLE, Use.OUT, BlockEquipment.F64, Detection.NONE, BlockMode.SEMI_AUTOMATIC, false, false);
    }

    private static Profile f64In() {
        return new Profile(LineLayout.DOUBLE, Use.IN, BlockEquipment.F64, Detection.NONE, BlockMode.SEMI_AUTOMATIC, false, false);
    }

    private static Profile autoFour(Use use) {
        return new Profile(LineLayout.DOUBLE, use, BlockEquipment.AUTO_FOUR, Detection.TRACK_CIRCUIT, BlockMode.AUTOMATIC, false, false);
    }

    private static InterlockingProject prepare(
            SurveyDocument doc, double ox, Map<String, Profile> profiles) {
        return configure(new InterlockingProject(List.of(doc), new InterlockingProject.Edits()), ox, profiles);
    }

    private static InterlockingProject configure(
            InterlockingProject raw, double ox, Map<String, Profile> profiles) {
        var coordToNum = turnoutNumbersByCoord(ox);
        var idByNum = new LinkedHashMap<String, String>();
        for (String ptId : raw.plan.of(InterlockingPlan.Kind.POINTS)) {
            var pt = raw.plan.devices.get(ptId).point();
            String num = coordToNum.get(coordKey(pt.x, pt.z));
            if (num != null) {
                raw.edits.names.put(ptId, num + "号岔");
                idByNum.put(num, ptId);
            }
        }
        raw.edits.paired.put(idByNum.get("1"), idByNum.get("3"));
        raw.edits.paired.put(idByNum.get("3"), idByNum.get("1"));
        raw.edits.paired.put(idByNum.get("2"), idByNum.get("4"));
        raw.edits.paired.put(idByNum.get("4"), idByNum.get("2"));
        for (var e : raw.station.ends.values()) {
            String num = raw.plan.signals.get(e.gate()).number();
            if (profiles.containsKey(num)) raw.station.configure(e.gate(), profiles.get(num));
        }
        raw.station.data.routes.keySet().removeIf(k -> !raw.station.allowed(raw.plan.ways.get(k)));
        raw.normalize();
        return raw;
    }

    private static String signal(InterlockingProject p, String number) {
        return p.plan.signals.entrySet().stream()
                .filter(e -> number.equals(e.getValue().number()))
                .findFirst()
                .orElseThrow(() -> new AssertionError("missing signal " + number))
                .getKey();
    }

    private static String lxzFor(InterlockingProject p, String signalId) {
        return p.edits.instances.keySet().stream()
                .filter(id -> "LXZ".equals(p.combinations.templateCode(id))
                        && p.edits.instances.get(id).children().values().stream().anyMatch(l -> signalId.equals(l.target())))
                .findFirst()
                .orElseThrow();
    }

    private static String qFor(InterlockingProject p, String trackId) {
        return p.edits.instances.keySet().stream()
                .filter(id -> "Q".equals(p.combinations.templateCode(id))
                        && p.edits.instances.get(id).children().values().stream().anyMatch(l -> trackId.equals(l.target())))
                .findFirst()
                .orElse(null);
    }

    private static String button(InterlockingProject p, String name) {
        return p.edits.panels.values().stream()
                .flatMap(panel -> panel.elements().entrySet().stream())
                .filter(e -> e.getValue().role() == Td5Layout.Role.BUTTON && name.equals(e.getValue().name()))
                .map(Map.Entry::getKey)
                .findFirst()
                .orElseThrow(() -> new AssertionError("missing button " + name));
    }

    private static InterlockingPlan.Way way(InterlockingProject p, String fromNum, String toNum) {
        String from = signal(p, fromNum), to = signal(p, toNum);
        return p.plan.ways.values().stream()
                .filter(w -> !w.block() && w.from().equals(from) && p.plan.terminal(w).equals(to))
                .findFirst()
                .orElseThrow();
    }

    private static void setApproach(DesignTrial t, InterlockingProject p, String gateId, Value v) {
        var term = p.station.terminal(gateId);
        assertNotNull(term, "entry gate missing terminal: " + p.name(gateId));
        t.mockExternal(ChannelKey.terminal(DIM, term.id(), ChannelKey.Port.JG1, ChannelKey.Direction.RX), v);
        t.mockExternal(ChannelKey.terminal(DIM, term.id(), ChannelKey.Port.LQ1, ChannelKey.Direction.RX), v);
    }

    private static void initTracks(DesignTrial t, InterlockingProject p) {
        for (var d : p.plan.devices.values())
            if (d.kind() == InterlockingPlan.Kind.TRACK || d.kind() == InterlockingPlan.Kind.STOCK)
                t.occupation(d.id(), OFF);
    }

    private static void initAll(DesignTrial t, InterlockingProject p) {
        for (var e : p.station.ends.values()) setApproach(t, p, e.gate(), OFF);
        initTracks(t, p);
    }

    private static void tickAll(RelayExchange ex, List<DesignTrial> trials, int n) {
        for (int i = 0; i < n; i++) ex.stepTrials(trials);
    }

    private static void press(RelayExchange ex, List<DesignTrial> trials, DesignTrial t, String btn) {
        t.button(btn, true);
        t.button(btn, false);
        tickAll(ex, trials, 3);
    }

    private static void openRoute(
            RelayExchange ex, List<DesignTrial> trials, DesignTrial t,
            InterlockingProject p, String fromNum, String toNum) {
        String fromId = signal(p, fromNum);
        String lxz = lxzFor(p, fromId);
        press(ex, trials, t, button(p, fromNum + " LA"));
        press(ex, trials, t, button(p, toNum + " LA"));
        for (int i = 0; i < 80; i++) {
            ex.stepTrials(trials);
            if (i >= 6
                    && t.current(p, new Page(lxz, "@LXJ")) == ON
                    && t.current(p, new Page(fromId, "开放")) == ON) {
                tickAll(ex, trials, 6);
                return;
            }
        }
    }

    private static double estimateTextPx(String text, int size) {
        double w = 0;
        for (int i = 0; i < text.length(); i++) w += text.charAt(i) > 127 ? size : size * 0.58;
        return w;
    }

    @Test
    void bug1TwoAspectReverseExitPassesPreflightAndGenerateAndDefensiveAdapt() {
        UUID down = UUID.randomUUID(), up = UUID.randomUUID();
        var doc = doubleTrackStation("A", "清河站", 0, down, up, "西郊", "石桥", false, true, true, false);
        var profA = Map.of("XA", autoFour(Use.IN), "XFA", autoFour(Use.OUT), "SFA", f64Out(), "SA", f64In());
        var raw = prepare(doc, 0, profA);

        assertTrue(Station6502.signalProblems(raw).isEmpty(), () -> Station6502.signalProblems(raw).toString());
        var dep = new Departure6502(raw, doc.id().toString());
        for (String rev : List.of("XIA", "SIIA", "X3A", "S4A")) {
            String id = signal(raw, rev);
            assertTrue(dep.ways(id).isEmpty());
            assertEquals(2, dep.classify(id, List.of()).aspects(), rev);
        }

        var built = Station6502.generate(raw, standard).project();
        assertTrue(built.check().isEmpty());

        // Head with U installed and no enabled exits preserves 4-aspect compatibility.
        var docWithU = doubleTrackStation("A", "清河站", 0, down, up, "西郊", "石桥", false, true, false, false);
        var rawWithU = prepare(docWithU, 0, profA);
        var depWithU = new Departure6502(rawWithU, docWithU.id().toString());
        assertEquals(4, depWithU.classify(signal(rawWithU, "XIA"), List.of()).aspects());

        // Defensive ExitLamps6502.adapt strips L+U and U even if caller passes aspects=4 without U.
        var exitBase =
                standard.stream()
                        .map(p -> p.templates().get(p.root()))
                        .filter(t -> "EXIT_LIGHT".equals(t.id))
                        .findFirst()
                        .orElseThrow();
        var adapted = ExitLamps6502.adapt(exitBase, List.of("L", "H"), 4);
        var lampOut =
                adapted.graphs.values().stream()
                        .map(LogicGraph::output)
                        .filter(o -> o.op == LogicGraph.Op.LAMP)
                        .findFirst()
                        .orElseThrow();
        assertEquals(List.of("L", "H"), lampOut.rows.stream().map(LogicGraph.Rule::code).toList());
        assertTrue(lampOut.sources.stream().allMatch(s -> s != 0));
    }

    @Test
    void bug2SharedStraightEdgeAcrossTurnoutGeneratesPairedCrossoverCleanly() {
        UUID down = UUID.randomUUID(), up = UUID.randomUUID();
        var doc = doubleTrackStation("A", "清河站", 0, down, up, "西郊", "石桥", false, true, false, true);
        var profA = Map.of("XA", autoFour(Use.IN), "XFA", autoFour(Use.OUT), "SFA", f64Out(), "SA", f64In());
        var raw = prepare(doc, 0, profA);

        assertEquals(8, raw.station.flanks.forks.size(), "all 8 turnouts must be recognized");
        for (String num : List.of("1", "2", "3", "4")) {
            String ptId =
                    raw.plan.of(InterlockingPlan.Kind.POINTS).stream()
                            .filter(id -> (num + "号岔").equals(raw.edits.names.get(id)))
                            .findFirst()
                            .orElseThrow();
            assertTrue(raw.edits.normal.containsKey(ptId), "edits.normal missing for " + num + "号岔");
            assertEquals(2, raw.plan.arms.get(ptId).size(), "arms size != 2 for " + num + "号岔");
        }
        var built = Station6502.generate(raw, standard).project();
        assertTrue(built.check().isEmpty());
    }

    @Test
    void bug3DepartureLastThroatSectionUnlocksOnlyAfterExternalApproachAndAllowsOpposingReceiving() {
        UUID down = UUID.randomUUID(), up = UUID.randomUUID();
        var docA = doubleTrackStation("A", "清河站", 0, down, up, "西郊", "石桥", false, true, true, false);
        var docB = doubleTrackStation("B", "石桥站", 790, down, up, "清河", "东郊", true, false, true, false);
        var profA = Map.of("XA", autoFour(Use.IN), "XFA", autoFour(Use.OUT), "SFA", f64Out(), "SA", f64In());
        var profB = Map.of("XB", f64In(), "XFB", f64Out(), "SFB", autoFour(Use.OUT), "SB", autoFour(Use.IN));

        var stA = Station6502.generate(prepare(docA, 0, profA), standard).project();
        var stB = Station6502.generate(prepare(docB, 790, profB), standard).project();
        String sfa = signal(stA, "SFA"), sia = signal(stA, "SIA"), sa = signal(stA, "SA");
        String xb = signal(stB, "XB"), xfb = signal(stB, "XFB");

        var ex = new RelayExchange();
        ex.pair(stA.station.terminal(sfa).id(), stB.station.terminal(xb).id());
        ex.pair(stB.station.terminal(xfb).id(), stA.station.terminal(sa).id());

        // Standalone station with NO approach linked/mocked must still open departure cleanly!
        var soloA = new DesignTrial(stA);
        var soloB = new DesignTrial(stB);
        var soloTrials = List.of(soloA, soloB);
        initTracks(soloA, stA);
        initTracks(soloB, stB);
        tickAll(ex, soloTrials, 6);
        press(ex, soloTrials, soloA, Td5Layout.elementId(docA.id().toString(), "block/" + sfa, "YGA"));
        openRoute(ex, soloTrials, soloA, stA, "SIA", "SFA");
        assertEquals(ON, soloA.current(stA, new Page(lxzFor(stA, sia), "@LXJ")),
                "unlinked standalone approach must not block departure signal open");
        assertEquals(ON, soloA.get(sia, "L"), "2-aspect exit must light L");
        assertNotEquals(ON, soloA.get(sia, "U"), "2-aspect exit must not light U");

        // Strict 3-point check: clearing throat WITHOUT approach ON must stay locked!
        var depWay = way(stA, "SIA", "SFA");
        assertTrue(depWay.tracks().size() >= 2, "expected multi-section departure throat");
        var tA = new DesignTrial(stA);
        var tB = new DesignTrial(stB);
        var trials = List.of(tA, tB);
        initAll(tA, stA);
        initAll(tB, stB);
        tickAll(ex, trials, 6);
        press(ex, trials, tA, Td5Layout.elementId(docA.id().toString(), "block/" + sfa, "YGA"));
        openRoute(ex, trials, tA, stA, "SIA", "SFA");
        for (String tr : depWay.tracks()) {
            tA.occupation(tr, ON);
            tickAll(ex, trials, 6);
        }
        for (String tr : depWay.tracks()) {
            tA.occupation(tr, OFF);
            tickAll(ex, trials, 6);
        }
        tickAll(ex, trials, 64);
        String lastTrack = depWay.tracks().getLast();
        assertNotEquals(ON, tA.current(stA, new Page(qFor(stA, lastTrack), "@SJ")),
                "must NOT unlock last throat section without approach occupancy (3-point check)");

        // Real 3-point check: external approach ON before clearing last section -> all unlocked!
        tA = new DesignTrial(stA);
        tB = new DesignTrial(stB);
        trials = List.of(tA, tB);
        initAll(tA, stA);
        initAll(tB, stB);
        tickAll(ex, trials, 6);
        press(ex, trials, tA, Td5Layout.elementId(docA.id().toString(), "block/" + sfa, "YGA"));
        openRoute(ex, trials, tA, stA, "SIA", "SFA");
        for (String tr : depWay.tracks()) {
            tA.occupation(tr, ON);
            tickAll(ex, trials, 6);
        }
        setApproach(tA, stA, sfa, ON);
        setApproach(tB, stB, xb, ON);
        tickAll(ex, trials, 4);
        for (String tr : depWay.tracks()) {
            tA.occupation(tr, OFF);
            tickAll(ex, trials, 6);
        }
        tickAll(ex, trials, 64);
        for (String tr : depWay.tracks()) {
            String q = qFor(stA, tr);
            if (q != null) {
                assertEquals(ON, tA.current(stA, new Page(q, "@SJ")),
                        "departure throat section stuck locked: " + stA.name(tr));
            }
        }
        setApproach(tA, stA, sfa, OFF);
        tickAll(ex, trials, 4);

        // Opposing receiving route across paired crossover 2/4 (SA -> SIIA) opens immediately!
        openRoute(ex, trials, tA, stA, "SA", "SIIA");
        var saLxz = lxzFor(stA, sa);
        assertEquals(ON, tA.current(stA, new Page(saLxz, "@LXJ")),
                "opposing receiving route across paired crossover 2/4 must open after departure unlock");
    }

    @Test
    void separatePureIntervalAndStationExchangeLineSidePortsAndZpwCodes() {
        UUID down = UUID.randomUUID(), up = UUID.randomUUID();
        var docA = doubleTrackStation("A", "清河站", 0, down, up, "西郊", "石桥", false, true, true, false);
        var docB = doubleTrackStation("B", "石桥站", 790, down, up, "清河", "东郊", true, false, true, false);
        var docI = intervalDoc("ab_down", "ab_up", 290, 790, down, up, docA, docB, "A", "B");

        var profA = Map.of("XA", autoFour(Use.IN), "XFA", autoFour(Use.OUT), "SFA", f64Out(), "SA", f64In());
        var profB = Map.of("XB", f64In(), "XFB", f64Out(), "SFB", autoFour(Use.OUT), "SB", autoFour(Use.IN));
        var stA = Station6502.generate(prepare(docA, 0, profA), standard).project();
        var stB = Station6502.generate(prepare(docB, 790, profB), standard).project();
        var ivAB = Station6502.generate(new InterlockingProject(List.of(docI), new InterlockingProject.Edits()), standard).project();

        String sfa = signal(stA, "SFA"), xb = signal(stB, "XB");
        UUID tIdA = stA.station.terminal(sfa).id();
        UUID tIdB = stB.station.terminal(xb).id();
        String abDown =
                ivAB.plan.of(InterlockingPlan.Kind.TRACK).stream()
                        .filter(id -> ivAB.plan.devices.get(id).point().z == Z_IG)
                        .findFirst()
                        .orElseThrow();

        // Joint [docA, docI] keeps only the measured cut, never Station B metadata or axle heads.
        var jointEdits = new InterlockingProject.Edits();
        jointEdits.station.managedAreas.add(docA.id());
        jointEdits.station.managedAreas.add(docI.id());
        var jointA = Station6502.generate(
                configure(new InterlockingProject(List.of(docA, docI), jointEdits), 0, profA), standard).project();
        String jointDef = DrawingFields.definition(RelayPlanCodec.encode(new RelayPlan(jointA)));
        assertTrue(jointDef.contains(tIdA.toString()));
        assertFalse(jointDef.contains(tIdB.toString()), "remote terminal must stay on its own sheet");
        assertFalse(jointDef.contains(docB.id().toString()));
        assertFalse(jointDef.contains(docB.stationId().toString()));
        assertFalse(jointDef.contains("石桥站"));
        assertFalse(jointDef.contains("东郊"));

        // Pure interval AB codec round-trip succeeds without terminal identities.
        var ivPlan = RelayPlanCodec.decode(RelayPlanCodec.encode(new RelayPlan(ivAB)));
        assertFalse(ivPlan.externalWrites.isEmpty());
        assertFalse(ivPlan.externalReads.isEmpty());

        // Separate DesignTrials on one RelayExchange: NO mockExternal and NO manual area dir on ab_down!
        var ex = new RelayExchange();
        ex.pair(tIdA, tIdB);
        var tA = new DesignTrial(stA);
        var tB = new DesignTrial(stB);
        var tI = new DesignTrial(ivAB);
        var trials = List.of(tA, tB, tI);
        initTracks(tA, stA);
        initTracks(tB, stB);
        initTracks(tI, ivAB);
        tickAll(ex, trials, 6);

        // Station B entry signal XB aspect feedback (ASP_*) + live Port.DIR flow into pure interval AB -> ZPW-2000A code!
        tA.signal(stA, sfa, List.of("H"));
        for (var entry : List.of(
                Map.entry(List.of("L"), "L"),
                Map.entry(List.of("U1"), "U"),
                Map.entry(List.of("U1", "U2"), "UU"),
                Map.entry(List.of("H"), "HU"))) {
            tB.signal(stB, xb, entry.getKey());
            ex.stepTrials(trials);
            var step = tI.advance(ivAB, "", null);
            assertEquals(
                    entry.getValue(),
                    step.trackCodes().getOrDefault(abDown, Map.of()).get("下行"),
                    "aspect " + entry.getKey() + " must drive ZPW-2000A code on pure interval");
        }

        // Occupying ab_down in pure interval AB delivers JG1 & LQ1 into Station A & B without mocks.
        var depWay = way(stA, "SIA", "SFA");
        press(ex, trials, tA, Td5Layout.elementId(docA.id().toString(), "block/" + sfa, "YGA"));
        openRoute(ex, trials, tA, stA, "SIA", "SFA");
        for (String tr : depWay.tracks()) {
            tA.occupation(tr, ON);
            tickAll(ex, trials, 6);
        }
        tI.occupation(abDown, ON);
        tickAll(ex, trials, 4);
        assertEquals(ON, tB.current(stB, new Page(
                stB.edits.instances.keySet().stream()
                        .filter(id -> stB.name(id).startsWith("64F JB XB")).findFirst().orElseThrow(),
                "#approach")), "pure interval must deliver JG1=ON to Station B JB");
        for (String tr : depWay.tracks()) {
            tA.occupation(tr, OFF);
            tickAll(ex, trials, 6);
        }
        tickAll(ex, trials, 64);
        for (String tr : depWay.tracks()) {
            String q = qFor(stA, tr);
            if (q != null)
                assertEquals(ON, tA.current(stA, new Page(q, "@SJ")),
                        "pure interval LQ1=ON must unlock departure throat section " + stA.name(tr));
        }

        // RelayPlant round-trip with NO comm module paired exchanges line-side ports directly!
        var rawPlanA = new RelayPlan(stA);
        var plantA = RelayPlant.load(
                RelayExchangeTest.installedPlant("A", rawPlanA, tIdA.toString()).save());
        var plantI = RelayPlant.load(
                RelayExchangeTest.installedPlant("I", ivPlan, abDown).save());
        RelayExchangeTest.restoreField(plantA, plantI);
        for (var k : rawPlanA.terminals) {
            plantA.sim.endpoints.put(k, 0);
            stA.schema(k).initialFeedback().forEach((port, v) -> plantA.sim.input(k, port, Value.of(v)));
        }
        plantI.sim.endpoints.put(abDown, 0);
        plantI.sim.input(abDown, "占用", ON);
        plantI.sim.input(abDown, "接收有效", OFF);
        RelayExchange.transfer(List.of(plantA, plantI));
        var headSfa = lxzFor(stA, sfa);
        assertEquals(UNKNOWN, plantA.sim.inputs.getOrDefault(new Page(headSfa, "#arrived"), UNKNOWN),
                "an abnormal track is not a train entering the first departure block");
        plantI.sim.input(abDown, "接收有效", ON);
        plantA.sim.input(sfa, "显示 U", ON);
        plantA.sim.input(sfa, "显示 H", OFF);
        var cutXb = cutForSite(ivAB, stB.plan.signals.get(xb).cutId());
        var cutSfa = cutForSite(ivAB, stA.plan.signals.get(sfa).cutId());
        RelayExchange.transfer(List.of(plantA, plantI));
        assertEquals(ON, plantA.sim.inputs.get(new Page(headSfa, "#arrived")),
                "RelayPlant station must receive LQ1=ON from pure interval without comm modules");
        assertEquals(ON, plantI.sim.inputs.get(new Page(cutSfa, "显示 U")),
                "RelayPlant pure interval must receive ASP_U=ON from station without comm modules");
        assertEquals(OFF, plantI.sim.inputs.get(new Page(cutSfa, "显示 H")));
        assertEquals(UNKNOWN, plantI.sim.inputs.getOrDefault(new Page(cutXb, "显示 U"), UNKNOWN),
                "unrelated terminal must remain UNKNOWN");
    }

    @Test
    void bug3JointlyManagedIntervalApproachUnlocksLastDepartureSection() {
        UUID down = UUID.randomUUID(), up = UUID.randomUUID();
        var docA = doubleTrackStation("A", "清河站", 0, down, up, "西郊", "石桥", false, true, true, false);
        var docB = doubleTrackStation("B", "石桥站", 790, down, up, "清河", "东郊", true, false, true, false);
        var docI = intervalDoc("ab_down", "ab_up", 290, 790, down, up, docA, docB, "A", "B");

        var edits = new InterlockingProject.Edits();
        edits.station.managedAreas.add(docA.id());
        edits.station.managedAreas.add(docI.id());
        var profA = Map.of("XA", autoFour(Use.IN), "XFA", autoFour(Use.OUT), "SFA", f64Out(), "SA", f64In());
        var raw = configure(new InterlockingProject(List.of(docA, docI), edits), 0, profA);
        var stA = Station6502.generate(raw, standard).project();

        var profB = Map.of("XB", f64In(), "XFB", f64Out(), "SFB", autoFour(Use.OUT), "SB", autoFour(Use.IN));
        var stB = Station6502.generate(prepare(docB, 790, profB), standard).project();
        String sfa = signal(stA, "SFA"), xb = signal(stB, "XB");
        String abDownTrack =
                stA.plan.of(InterlockingPlan.Kind.TRACK).stream()
                        .filter(id -> docI.id().toString().equals(stA.plan.devices.get(id).area())
                                && stA.plan.devices.get(id).point().z == Z_IG)
                        .findFirst()
                        .orElseThrow();

        var ex = new RelayExchange();
        ex.pair(stA.station.terminal(sfa).id(), stB.station.terminal(xb).id());
        var tA = new DesignTrial(stA);
        var tB = new DesignTrial(stB);
        var trials = List.of(tA, tB);
        initAll(tA, stA);
        initAll(tB, stB);
        tickAll(ex, trials, 6);

        var depWay = way(stA, "SIA", "SFA");
        press(ex, trials, tA, Td5Layout.elementId(docA.id().toString(), "block/" + sfa, "YGA"));
        openRoute(ex, trials, tA, stA, "SIA", "SFA");
        for (String tr : depWay.tracks()) {
            tA.occupation(tr, ON);
            tickAll(ex, trials, 6);
        }
        tA.occupation(abDownTrack, ON);
        tickAll(ex, trials, 4);
        for (String tr : depWay.tracks()) {
            tA.occupation(tr, OFF);
            tickAll(ex, trials, 6);
        }
        tickAll(ex, trials, 64);
        for (String tr : depWay.tracks()) {
            String q = qFor(stA, tr);
            if (q != null) {
                assertEquals(ON, tA.current(stA, new Page(q, "@SJ")),
                        "jointly managed departure throat section stuck locked: " + stA.name(tr));
            }
        }
    }

    @Test
    void td5RendersCrispNonOverlapping64FSubLabelsAcrossFourSlotStation() {
        UUID down = UUID.randomUUID(), up = UUID.randomUUID();
        var docB = doubleTrackStation("B", "石桥站", 0, down, up, "清河", "柳庄", true, true, true, false);
        var profB = Map.of("XB", f64In(), "XFB", f64Out(), "SFB", f64Out(), "SB", f64In());
        var stB = Station6502.generate(prepare(docB, 0, profB), standard).project();
        var panel = stB.edits.panels.get(docB.id().toString());
        var modes = Station6502.blockModes(stB, docB.id().toString());
        assertEquals(4, modes.size());

        for (var entry : modes.entrySet()) {
            String gate = entry.getKey();
            var kind = entry.getValue();
            String source = "block/" + gate;
            var expected =
                    kind.send()
                            ? List.of("预告", "开通", "占用")
                            : List.of("复原", "空闲", "占用");
            var codes = List.of(kind.send() ? "YGA" : "FUA", "OPEN", "LOCKED");
            for (int i = 0; i < 3; i++) {
                String eid = Td5Layout.elementId(docB.id().toString(), source, codes.get(i));
                var fix =
                        panel.fixtures().stream()
                                .filter(f -> eid.equals(f.element()))
                                .findFirst()
                                .orElseThrow();
                String caption = expected.get(i);
                assertTrue(
                        panel.labels().stream()
                                .anyMatch(
                                        l ->
                                                caption.equals(l.text())
                                                        && Math.abs(l.pos().x() - fix.pos().x()) < 0.01
                                                        && Math.abs(l.pos().y() - (fix.pos().y() - 0.72)) < 0.01
                                                        && l.size() == 6),
                        "missing sub-label " + caption + " for " + stB.name(gate) + " " + codes.get(i));
            }
        }

        var blockLabels =
                panel.labels().stream()
                        .filter(l -> l.pos().y() > panel.rows() - 4.0)
                        .toList();
        for (var l : blockLabels) {
            double halfW = estimateTextPx(l.text(), l.size()) / (2.0 * Td5Layout.WIDTH);
            double halfH = l.size() / (2.0 * Td5Layout.HEIGHT);
            assertTrue(l.pos().x() - halfW >= 0 && l.pos().x() + halfW <= panel.columns(), l.text());
            assertTrue(l.pos().y() - halfH >= 0 && l.pos().y() + halfH <= panel.rows(), l.text());
        }
        for (int i = 0; i < blockLabels.size(); i++) {
            for (int j = i + 1; j < blockLabels.size(); j++) {
                var a = blockLabels.get(i);
                var b = blockLabels.get(j);
                double aw = estimateTextPx(a.text(), a.size()) / (2.0 * Td5Layout.WIDTH);
                double bw = estimateTextPx(b.text(), b.size()) / (2.0 * Td5Layout.WIDTH);
                double ah = a.size() / (2.0 * Td5Layout.HEIGHT);
                double bh = b.size() / (2.0 * Td5Layout.HEIGHT);
                boolean ox = Math.min(a.pos().x() + aw, b.pos().x() + bw) - Math.max(a.pos().x() - aw, b.pos().x() - bw) > 0.01;
                boolean oy = Math.min(a.pos().y() + ah, b.pos().y() + bh) - Math.max(a.pos().y() - ah, b.pos().y() - bh) > 0.01;
                assertFalse(ox && oy, () -> "overlapping block labels: " + a + " vs " + b);
            }
        }
    }

    private static RelayPlant loadBoundPlant(
            String name, RelayPlan plan, Collection<String> boundDevices) {
        var plant = new RelayPlant(UUID.randomUUID(), name, DIM, plan);
        for (int r = 0; r < plan.racks; r++) {
            plant.install(
                    RelayPlant.Kind.RACK,
                    new net.minecraft.core.BlockPos(r * 4, 64, 0),
                    net.minecraft.core.Direction.NORTH,
                    2,
                    3);
        }
        var firstRack = plant.units.values().iterator().next();
        for (var other : plant.units.values())
            if (other != firstRack && other.kind() == RelayPlant.Kind.RACK)
                plant.link(firstRack, other, false);
        var frame =
                plant.install(
                        RelayPlant.Kind.FRAME,
                        new net.minecraft.core.BlockPos(0, 64, 4),
                        net.minecraft.core.Direction.NORTH,
                        2,
                        3);
        plant.link(firstRack, frame, false);
        for (String dev : boundDevices) plant.bind(frame, dev);
        for (var s : plan.list) plant.sim.insert(s, true);
        var loaded = RelayPlant.load(plant.save());
        for (var k : plan.terminals) loaded.sim.endpoints.put(k, 0);
        return loaded;
    }

    private static String cutForSite(InterlockingProject p, UUID cutId) {
        return p.plan.signals.entrySet().stream()
                .filter(
                        e ->
                                e.getValue().terminal() == null
                                        && e.getValue().cutId().equals(cutId))
                .findFirst()
                .orElseThrow()
                .getKey();
    }

    private static SurveyDocument withTerminalAxleHead(
            SurveyDocument doc, String gateNumber, String edge, double at, double x, double z, UUID headId) {
        var tag = SurveyDocumentCodec.encode(doc);
        var map = tag.getCompound("Map");
        var headTag = pointNbt(edge, at, new Vec3(x, Y, z));
        headTag.putBoolean("Forward", true);
        headTag.putUUID("Id", headId);
        var gates = map.getList("Gates", Tag.TAG_COMPOUND);
        for (int i = 0; i < gates.size(); i++) {
            var g = gates.getCompound(i);
            if (gateNumber.equals(g.getString("Number")) && g.contains("Terminal", Tag.TAG_COMPOUND)) {
                g.getCompound("Terminal").put("Head", headTag.copy());
            }
        }
        var axles = map.getList("AxleCounters", Tag.TAG_COMPOUND);
        axles.add(headTag.copy());
        map.put("AxleCounters", axles);
        return SurveyDocumentCodec.decode(tag);
    }

    @Test
    void threeMachineDoubleTrackLiveRelayPlantSimultaneousOppositeDirectionCoding() {
        UUID down = UUID.randomUUID(), up = UUID.randomUUID();
        var docA = doubleTrackStation("A", "清河站", 0, down, up, "西郊", "石桥", false, true, true, false);
        var docB = doubleTrackStation("B", "石桥站", 790, down, up, "清河", "东郊", true, false, true, false);
        var docI = intervalDoc("ab_down", "ab_up", 290, 790, down, up, docA, docB, "A", "B");

        var profA = Map.of("XA", autoFour(Use.IN), "XFA", autoFour(Use.OUT), "SFA", f64Out(), "SA", f64In());
        var profB = Map.of("XB", f64In(), "XFB", f64Out(), "SFB", autoFour(Use.OUT), "SB", autoFour(Use.IN));
        var stA = Station6502.generate(prepare(docA, 0, profA), standard).project();
        var stB = Station6502.generate(prepare(docB, 790, profB), standard).project();
        var ivAB = Station6502.generate(new InterlockingProject(List.of(docI), new InterlockingProject.Edits()), standard).project();

        var planA = RelayPlanCodec.decode(RelayPlanCodec.encode(new RelayPlan(stA)));
        var planB = RelayPlanCodec.decode(RelayPlanCodec.encode(new RelayPlan(stB)));
        var planI = RelayPlanCodec.decode(RelayPlanCodec.encode(new RelayPlan(ivAB)));

        String sfa = signal(stA, "SFA"), sa = signal(stA, "SA");
        String xb = signal(stB, "XB"), xfb = signal(stB, "XFB");
        UUID tSfa = stA.station.terminal(sfa).id(), tSa = stA.station.terminal(sa).id();
        UUID tXb = stB.station.terminal(xb).id(), tXfb = stB.station.terminal(xfb).id();
        String abDown =
                ivAB.plan.of(InterlockingPlan.Kind.TRACK).stream()
                        .filter(id -> ivAB.plan.devices.get(id).point().z == Z_IG)
                        .findFirst()
                        .orElseThrow();
        String abUp =
                ivAB.plan.of(InterlockingPlan.Kind.TRACK).stream()
                        .filter(id -> ivAB.plan.devices.get(id).point().z == Z_IIG)
                        .findFirst()
                        .orElseThrow();

        var plantA = loadBoundPlant("A", planA, List.of(tSfa.toString(), tSa.toString()));
        var plantB = loadBoundPlant("B", planB, List.of(tXb.toString(), tXfb.toString()));
        var plantI = loadBoundPlant("AB", planI, List.of(abDown, abUp));
        RelayExchangeTest.restoreField(plantA, plantB, plantI);
        for (var k : planA.terminals)
            stA.schema(k).initialFeedback().forEach((port, v) -> plantA.sim.input(k, port, Value.of(v)));
        for (var k : planB.terminals)
            stB.schema(k).initialFeedback().forEach((port, v) -> plantB.sim.input(k, port, Value.of(v)));
        for (var k : planI.terminals)
            ivAB.schema(k).initialFeedback().forEach((port, v) -> plantI.sim.input(k, port, Value.of(v)));

        // Simultaneous opposing greens with opposing reverse reds; ZERO manual area.下行 / area.上行 inputs!
        stB.schema(xb).signalFeedback(List.of("L"))
                .forEach((port, v) -> plantB.sim.input(xb, port, Value.of(v)));
        stA.schema(sfa).signalFeedback(List.of("H"))
                .forEach((port, v) -> plantA.sim.input(sfa, port, Value.of(v)));
        stA.schema(sa).signalFeedback(List.of("L"))
                .forEach((port, v) -> plantA.sim.input(sa, port, Value.of(v)));
        stB.schema(xfb).signalFeedback(List.of("H"))
                .forEach((port, v) -> plantB.sim.input(xfb, port, Value.of(v)));

        for (int t = 0; t < 4; t++) {
            RelayExchange.transfer(List.of(plantA, plantI, plantB));
            plantA.sim.tick(t);
            plantB.sim.tick(t);
            plantI.sim.tick(t);
        }
        assertEquals("L", plantI.sim.codes.get(abDown).get("下行"));
        assertEquals("无码", plantI.sim.codes.get(abDown).get("上行"));
        assertEquals("无码", plantI.sim.codes.get(abUp).get("下行"));
        assertEquals("L", plantI.sim.codes.get(abUp).get("上行"));

        // Conflicting DIR (both ends of ab_down claiming receiving simultaneously) forces ab_down to 无码 while ab_up stays L.
        String cutSfa = cutForSite(ivAB, stA.plan.signals.get(sfa).cutId());
        plantI.sim.input(cutSfa, LinePorts.DIR_FEEDBACK, ON);
        plantI.sim.tick(5);
        assertEquals("无码", plantI.sim.codes.get(abDown).get("下行"));
        assertEquals("无码", plantI.sim.codes.get(abDown).get("上行"));
        assertEquals("L", plantI.sim.codes.get(abUp).get("上行"));
    }

    @Test
    void fullAtlasImportPureIntervalMatchesSoloImportAcrossAllThreeScopes() {
        UUID down = UUID.randomUUID(), up = UUID.randomUUID();
        var docA = doubleTrackStation("A", "清河站", 0, down, up, "西郊", "石桥", false, true, true, false);
        var docB = doubleTrackStation("B", "石桥站", 790, down, up, "清河", "东郊", true, false, true, false);
        var docI = intervalDoc("ab_down", "ab_up", 290, 790, down, up, docA, docB, "A", "B");

        var atlasCases =
                List.of(
                        List.of(docI),
                        List.of(docA, docI),
                        List.of(docA, docI, docB));
        RelayPlan baseline = null;
        for (var papers : atlasCases) {
            var edits = new InterlockingProject.Edits();
            edits.station.managedAreas.add(docI.id());
            var raw = new InterlockingProject(papers, edits);
            var roundTripped = DesignFiles.decode(DesignFiles.encode(raw));
            var built = Station6502.generate(roundTripped, standard).project();
            var plan = RelayPlanCodec.decode(RelayPlanCodec.encode(new RelayPlan(built)));
            assertEquals(8, plan.externalWrites.size(), "scope size=" + papers.size());
            assertEquals(36, plan.externalReads.size(), "scope size=" + papers.size());
            long dirReads =
                    plan.externalReads.values().stream()
                            .filter(
                                    r ->
                                            r.channel().local() != null
                                                    && r.channel().local().port()
                                                            == ChannelKey.Port.DIR
                                                    && r.requireLinked())
                            .count();
            long aspReads =
                    plan.externalReads.values().stream()
                            .filter(
                                    r ->
                                            r.channel().local() != null
                                                    && r.channel().local().port()
                                                            != ChannelKey.Port.DIR
                                                    && r.requireLinked())
                            .count();
            assertEquals(4, dirReads, "DIR loss cannot be substituted by the default running direction");
            assertEquals(32, aspReads, "expected 32 ASP_* RX reads with requireLinked=true");
            if (baseline == null) {
                baseline = plan;
            } else {
                assertEquals(baseline.externalWrites, plan.externalWrites, "scope size=" + papers.size());
                assertEquals(baseline.externalReads, plan.externalReads, "scope size=" + papers.size());
            }

            // Switching managedAreas from full available atlas (after DesignEditSession/DesignApplication double-localDrawings) also matches!
            if (papers.size() > 1) {
                var full = new InterlockingProject(papers, new InterlockingProject.Edits());
                var switchEdits = new InterlockingProject.Edits();
                switchEdits.station.managedAreas.add(docI.id());
                var switched = new InterlockingProject(full.available, switchEdits);
                var switchedBuilt = Station6502.generate(switched, standard).project();
                var switchedPlan =
                        RelayPlanCodec.decode(RelayPlanCodec.encode(new RelayPlan(switchedBuilt)));
                assertEquals(baseline.externalWrites, switchedPlan.externalWrites);
                assertEquals(baseline.externalReads, switchedPlan.externalReads);
            }
        }
    }

    @Test
    void coManagedStationAndIntervalExchangesWithIndependentStationWithoutLeakingPeerMetadata() {
        UUID down = UUID.randomUUID(), up = UUID.randomUUID();
        var docA = doubleTrackStation("A", "清河站", 0, down, up, "西郊", "石桥", false, true, true, false);
        var baseB = doubleTrackStation("B", "石桥站", 790, down, up, "清河", "东郊", true, false, true, false);
        UUID farHeadId = UUID.randomUUID();
        var docB = withTerminalAxleHead(baseB, "XB", "ab_down", 790.5, 790.5, Z_IG, farHeadId);
        var docI = intervalDoc("ab_down", "ab_up", 290, 790, down, up, docA, docB, "A", "B");

        var profA = Map.of("XA", autoFour(Use.IN), "XFA", autoFour(Use.OUT), "SFA", f64Out(), "SA", f64In());
        var profB = Map.of("XB", f64In(), "XFB", f64Out(), "SFB", autoFour(Use.OUT), "SB", autoFour(Use.IN));

        var jointEdits = new InterlockingProject.Edits();
        jointEdits.station.managedAreas.add(docA.id());
        jointEdits.station.managedAreas.add(docI.id());
        var jointRaw =
                configure(new InterlockingProject(List.of(docA, docI), jointEdits), 0, profA);
        var jointA = Station6502.generate(jointRaw, standard).project();
        var stB = Station6502.generate(prepare(docB, 790, profB), standard).project();

        var encodedJoint = RelayPlanCodec.encode(new RelayPlan(jointA));
        var planJointA = RelayPlanCodec.decode(encodedJoint);
        var planB = RelayPlanCodec.decode(RelayPlanCodec.encode(new RelayPlan(stB)));

        String jointDef =
                DrawingFields.definition(encodedJoint);
        String jointEditFields =
                DrawingFields.edits(DesignFiles.edits(DesignFiles.decode(encodedJoint.getCompound("Source")).edits));
        String sfa = signal(jointA, "SFA"), sa = signal(jointA, "SA");
        String xb = signal(stB, "XB"), xfb = signal(stB, "XFB");
        UUID tSfa = jointA.station.terminal(sfa).id(), tSa = jointA.station.terminal(sa).id();
        UUID tXb = stB.station.terminal(xb).id(), tXfb = stB.station.terminal(xfb).id();

        assertFalse(jointDef.contains(tXb.toString()), "remote terminal must stay on its own sheet");
        assertFalse(jointDef.contains(tXfb.toString()), "remote terminal must stay on its own sheet");
        for (String forbidden :
                List.of(
                        farHeadId.toString(),
                        docB.id().toString(),
                        docB.stationId().toString(),
                        "石桥站",
                        "东郊",
                        "\"XB\"",
                        "\"XFB\"")) {
            assertFalse(jointDef.contains(forbidden), "leaked into Definition: " + forbidden);
            assertFalse(jointEditFields.contains(forbidden), "leaked into Edits: " + forbidden);
        }

        String abDown =
                jointA.plan.of(InterlockingPlan.Kind.TRACK).stream()
                        .filter(
                                id ->
                                        docI.id().toString().equals(jointA.plan.devices.get(id).area())
                                                && jointA.plan.devices.get(id).point().z == Z_IG)
                        .findFirst()
                        .orElseThrow();
        var plantJoint = loadBoundPlant("A+AB", planJointA, List.of(tSfa.toString(), tSa.toString(), abDown));
        var plantB = loadBoundPlant("B", planB, List.of(tXb.toString(), tXfb.toString()));
        RelayExchangeTest.restoreField(plantJoint, plantB);
        for (var k : planJointA.terminals)
            jointA.schema(k).initialFeedback().forEach((port, v) -> plantJoint.sim.input(k, port, Value.of(v)));
        for (var k : planB.terminals)
            stB.schema(k).initialFeedback().forEach((port, v) -> plantB.sim.input(k, port, Value.of(v)));

        // Occupy abDown on co-managed [A, AB] and set XB green on independent [B] (zero manual area dir!).
        plantJoint.sim.input(abDown, "占用", ON);
        stB.schema(xb).signalFeedback(List.of("L"))
                .forEach((port, v) -> plantB.sim.input(xb, port, Value.of(v)));
        jointA.schema(sfa).signalFeedback(List.of("H"))
                .forEach((port, v) -> plantJoint.sim.input(sfa, port, Value.of(v)));

        for (int t = 0; t < 4; t++) {
            RelayExchange.transfer(List.of(plantJoint, plantB));
            plantJoint.sim.tick(t);
            plantB.sim.tick(t);
        }
        String jbXb =
                stB.edits.instances.keySet().stream()
                        .filter(id -> stB.name(id).startsWith("64F JB XB"))
                        .findFirst()
                        .orElseThrow();
        String lxzXb = lxzFor(stB, xb);
        assertEquals(ON, plantB.sim.inputs.get(new Page(jbXb, "#approach")), "independent B must receive JG1=ON");
        assertEquals(ON, plantB.sim.inputs.get(new Page(lxzXb, "#arrived")), "independent B must receive LQ1=ON");
        assertEquals("L", plantJoint.sim.codes.get(abDown).get("下行"), "co-managed [A, AB] must emit 下行=L from live B DIR+ASP_L");
        assertEquals("无码", plantJoint.sim.codes.get(abDown).get("上行"));

        // Switch XB to calling-on aspect H+B (显示 HB) -> ASP_HB crosses the station boundary to emit HB code.
        stB.schema(xb).signalFeedback(List.of("H", "B"))
                .forEach((port, v) -> plantB.sim.input(xb, port, Value.of(v)));
        for (int t = 4; t < 8; t++) {
            RelayExchange.transfer(List.of(plantJoint, plantB));
            plantJoint.sim.tick(t);
            plantB.sim.tick(t);
        }
        assertEquals(
                "HB",
                plantJoint.sim.codes.get(abDown).get("下行"),
                "calling-on aspect H+B on B entry must cross boundary via ASP_HB and emit 下行=HB");
    }

    @Test
    void aJointAloneDoesNotEndTheFirstDepartureBlock() {
        UUID down = UUID.randomUUID(), up = UUID.randomUUID();
        var west = doubleTrackStation("A", "甲", 0, down, up, "西", "乙", false, false, true, false);
        var east = doubleTrackStation("B", "乙", 790, down, up, "甲", "东", false, false, true, false);
        var doc = intervalDoc("ab_down", "ab_up", 290, 790, down, up, west, east, "A", "B", true);
        var station = Station6502.generate(prepare(west, 0, Map.of("XA", autoFour(Use.IN),
                "XFA", autoFour(Use.OUT), "SFA", autoFour(Use.OUT), "SA", autoFour(Use.IN))), standard).project();
        var line = Station6502.generate(new InterlockingProject(List.of(doc),
                new InterlockingProject.Edits()), standard).project();
        var tracks = line.plan.of(InterlockingPlan.Kind.TRACK).stream()
                .filter(id -> line.plan.devices.get(id).point().z == Z_IG)
                .sorted(Comparator.comparingDouble(id -> line.plan.devices.get(id).point().x)).toList();
        assertEquals(3, tracks.size());
        var print = RelayPlanCodec.decode(RelayPlanCodec.encode(new RelayPlan(line)));
        var id = station.station.terminal(signal(station, "SFA")).id();
        var exit = signal(station, "SIA");
        for (int occupied = 0; occupied < 3; occupied++) {
            var a = new DesignTrial(station);
            var i = new DesignTrial(line);
            initTracks(a, station);
            initTracks(i, line);
            var ex = new RelayExchange();
            var trials = List.of(a, i);
            i.occupation(tracks.get(occupied), ON);
            tickAll(ex, trials, 8);
            openRoute(ex, trials, a, station, "SIA", "SFA");
            assertEquals(Value.of(occupied == 2), a.get(exit, "开放"), "占用段 " + occupied);
            var rx = ChannelKey.Direction.RX;
            var values = ex.snapshot().values();
            assertEquals(Value.of(occupied != 2), values.get(ChannelKey.terminal(DIM, id, ChannelKey.Port.LQ1, rx)));
            assertEquals(ON, values.get(ChannelKey.terminal(DIM, id, ChannelKey.Port.JG1, rx)));
        }
        assertTrue(print.externalWrites.stream().anyMatch(w -> w.channel().local().port() == ChannelKey.Port.LQ2));

        assertAutomaticIndications(station, line, east, tracks.getLast(), BlockEquipment.AUTO_FOUR);
        var out = new Profile(LineLayout.DOUBLE, Use.OUT, BlockEquipment.AUTO_THREE,
                Detection.TRACK_CIRCUIT, BlockMode.AUTOMATIC, false, false);
        var three = Station6502.generate(prepare(west, 0, Map.of("XA", autoFour(Use.IN),
                "XFA", autoFour(Use.OUT), "SFA", out, "SA", autoFour(Use.IN))), standard).project();
        assertAutomaticIndications(three, line, east, tracks.getLast(), BlockEquipment.AUTO_THREE);
    }

    private void assertAutomaticIndications(InterlockingProject station, InterlockingProject line,
                                            SurveyDocument east, String secondBlock, BlockEquipment type) {
        var in = new Profile(LineLayout.DOUBLE, Use.IN, type, Detection.TRACK_CIRCUIT,
                BlockMode.AUTOMATIC, false, false);
        var exit = signal(station, "SIA");
        var far = Station6502.generate(prepare(east, 790, Map.of("XB", in,
                "XFB", autoFour(Use.OUT), "SFB", autoFour(Use.OUT), "SB", autoFour(Use.IN))), standard).project();
        var a = new DesignTrial(station);
        var b = new DesignTrial(far);
        var i = new DesignTrial(line);
        initTracks(a, station);
        initTracks(b, far);
        initTracks(i, line);
        var trials = List.of(a, i, b);
        var ex = new RelayExchange();
        b.signal(far, signal(far, "XB"), List.of("H"));
        tickAll(ex, trials, 12);
        openRoute(ex, trials, a, station, "SIA", "SFA");
        assertEquals(ON, a.get(exit, type == BlockEquipment.AUTO_FOUR ? "显示 LU" : "显示 L"), "two blocks to a closed entry");
        b.signal(far, signal(far, "XB"), List.of("L"));
        tickAll(ex, trials, 18);
        assertEquals(ON, a.get(exit, "显示 L"), "open entry beyond two blocks");
        i.occupation(secondBlock, ON);
        tickAll(ex, trials, 18);
        assertEquals(ON, a.get(exit, "显示 U"), "only the first block remains clear");
    }
}
