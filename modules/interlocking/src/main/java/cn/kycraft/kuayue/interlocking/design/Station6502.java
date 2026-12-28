package cn.kycraft.kuayue.interlocking.design;

import cn.kycraft.kuayue.interlocking.plan.*;
import cn.kycraft.kuayue.interlocking.plan.SwitchZones.SwitchZone;
import cn.kycraft.kuayue.interlocking.survey.*;

import net.minecraft.world.phys.Vec3;

import static cn.kycraft.kuayue.interlocking.design.CombinationTemplate.*;
import static cn.kycraft.kuayue.interlocking.plan.InterlockingPlan.*;
import static cn.kycraft.kuayue.interlocking.survey.SurveyRails.SignalKind.*;

import cn.kycraft.kuayue.interlocking.design.BusTopology.Leg;

import java.util.*;

/** Builds ordinary editable combinations and wiring on a detached project, in two passes. */
public final class Station6502 {
    public record Drawing(InterlockingProject project, String bus) {}

    public static final class Problem extends IllegalArgumentException {
        public final String device;

        Problem(String device, String text) {
            super(text);
            this.device = device;
        }
    }

    public static Drawing generate(InterlockingProject source, Collection<Pack> standard) {
        var job = new Station6502(source, standard);
        try {
            job.build();
            var drawing = job.mergeLibrary(source);
            var issues = drawing.check();
            require(issues.isEmpty(), String.join("\n", issues.stream().limit(10).toList()));
            return new Drawing(drawing, job.firstBus);
        } catch (Problem e) {
            throw e;
        } catch (IllegalArgumentException e) {
            throw job.problem(job.current, e.getMessage());
        }
    }

    private InterlockingProject mergeLibrary(InterlockingProject source) {
        CombinationTemplate.mergeLibrary(edits, source.edits.templates);
        return new InterlockingProject(source.available, edits);
    }

    static List<Problem> blockProblems(InterlockingProject p) {
        var issues = new ArrayList<Problem>();
        for (var e : p.station.ends.values()) {
            if (!p.station.manages(e.area())
                    || p.plan.areaKinds.get(e.area()) != AreaKind.STATION) continue;
            if (!e.directionIssue().isEmpty()) {
                issues.add(problem(p, e.gate(), e.directionIssue()));
            } else if ((e.receivingBand().isEmpty() || e.departingBand().isEmpty())
                    && !e.missingIssue().isEmpty()) {
                issues.add(problem(p, e.gate(), e.missingIssue()));
            } else {
                String layoutConflict = p.station.layoutConflict(e);
                if (!layoutConflict.isEmpty())
                    issues.add(problem(p, e.gate(), layoutConflict));
            }
        }
        for (var w : p.plan.ways.values()) {
            if (!w.block() || !p.station.manages(w.area()) || !p.station.blockBand(w).isEmpty())
                continue;
            var why = p.station.blockIssue(w);
            issues.add(
                    problem(
                            p,
                            w.id(),
                            why.isEmpty() ? "无法唯一确定发码行别，请在测绘图上核对正线起终点和上行、下行" : why));
        }
        if (issues.isEmpty()) {
            for (var conflict : p.station.routeMileageConflicts())
                issues.add(new Problem("", conflict));
        }
        return issues;
    }

    // Preflight a newly imported drawing without creating a panel, a bus or any combinations.
    public static List<String> signalProblems(InterlockingProject p) {
        var problems = new ArrayList<String>();
        for (var issue : blockProblems(p)) problems.add(issue.getMessage());
        for (var sheet : p.sheets) {
            String area = sheet.id().toString();
            if (!p.station.manages(area) || p.plan.areaKinds.get(area) != AreaKind.STATION)
                continue;
            var departures = new Departure6502(p, area);
            for (String key : p.plan.of(Kind.SIGNAL)) {
                if (!p.plan.devices.get(key).area().equals(area)
                        || p.plan.external.contains(key)) continue;
                var gate = p.plan.signals.get(key);
                try {
                    SignalLamps6502.resolve(gate, p.lamps(key));
                    if (gate.kind() == EXIT) {
                        var ways = departures.ways(key);

                        if (ways.stream().allMatch(w -> p.station.problem(w.to()).isEmpty()))
                            departures.classify(key, ways);
                    }
                } catch (IllegalArgumentException error) {
                    problems.add(problem(p, key, error.getMessage()).getMessage());
                }
            }
        }
        return problems;
    }

    private final Map<String, Integer> aspects = new HashMap<>();
    private final Map<String, SignalLamps6502> lenses = new HashMap<>();
    private final List<StationWiring6502.Indication> indications = new ArrayList<>();
    private final Set<String> insideShunts = new LinkedHashSet<>();
    private final Set<String> mainReversePoints = new LinkedHashSet<>();
    private final Map<String, String> shuntLights = new LinkedHashMap<>();
    private String current = "";
    private final Set<String> dual = new LinkedHashSet<>(), secondary = new LinkedHashSet<>();
    private final List<Runnable> options = new ArrayList<>();
    final InterlockingProject p;
    private final InterlockingPlan plan;
    private final StationClearance clearance;
    private final List<SurveyDocument> managedDocs;
    private final List<SurveyDocument> stationDocs;
    private final InterlockingProject.Edits edits;
    private Td5Layout panel;
    private String currentArea = "";
    private String currentBus = "";
    private String firstBus = "";
    private Vec3 localAxis = new Vec3(1, 0, 0);
    private Vec3 localNormal = new Vec3(0, 0, 1);
    private double currentStockMeanX = 0;
    private List<SwitchZone> currentZones = List.of();
    private final Map<String, SwitchZone> zoneByDevice = new HashMap<>();
    private final Map<String, SwitchZone> zoneByF = new LinkedHashMap<>();
    private final Map<String, Boolean> stockLeftByF = new LinkedHashMap<>();
    private final Set<String> stockTracks = new HashSet<>();
    private final Map<String, CombinationTemplate> library = new TreeMap<>();
    private final Map<String, String> pairs;
    private final Map<String, String> zone = new LinkedHashMap<>(),
            q = new HashMap<>(),
            swap = new HashMap<>(),
            branchControl = new HashMap<>(),
            stockByExit = new LinkedHashMap<>(),
            aux = new LinkedHashMap<>(),
            head = new LinkedHashMap<>(),
            through = new LinkedHashMap<>(),
            f = new HashMap<>(),
            power = new HashMap<>();
    private final Map<String, Arms> forks = new LinkedHashMap<>();
    private final Map<String, List<String>> byStock = new LinkedHashMap<>();

    private record Arms(Leg toe, Leg normal, Leg reverse) {}

    private static void require(boolean b, String why) {
        if (!b) throw new IllegalArgumentException(why);
    }

    private static <T> T one(Collection<T> seq, String why) {
        require(seq.size() == 1, why + " 候选 " + seq.size());
        return seq.iterator().next();
    }

    private Station6502(InterlockingProject src, Collection<Pack> standard) {
        managedDocs =
                src.sheets.stream()
                        .filter(d -> d.id() != null && src.station.manages(d.id().toString()))
                        .toList();
        require(src.edits.draft == null && !managedDocs.isEmpty(), "请选择受管测绘图");
        require(
                src.edits.instances.isEmpty() && src.edits.buses.isEmpty(),
                "本工程已有组合或总线。请在未装配的站场上生成，原图不会被覆盖。");
        edits = DesignFiles.decodeEdits(DesignFiles.edits(src.edits));
        // Generate against the shipped definitions alone. Uninstantiated project
        // templates must never become an implicit replacement for a standard circuit.
        edits.templates.clear();
        p = new InterlockingProject(managedDocs, edits);
        plan = p.plan;
        clearance = new StationClearance(p);
        stationDocs =
                managedDocs.stream()
                        .filter(d -> plan.areaKinds.get(d.id().toString()) == AreaKind.STATION)
                        .toList();
        for (var pack : standard) {
            var t = pack.main();
            // Practice packs deliberately reuse LXZ, DD and Q. Only bind the
            // shipped standard definitions, even when multiple libraries are open.
            var uuid =
                    switch (t.id) {
                        case "ENTRY_LIGHT" -> "707021c7-14f6-32ae-b30a-cc616a7998d9";
                        case "EXIT_LIGHT" -> "97373a6a-09bb-3d4c-a341-845e560e300c";
                        default -> key("bench/6502-v2/" + t.id);
                    };
            if (!uuid.equals(t.uuid)) continue;
            if (library.putIfAbsent(t.id, t.copy()) != null)
                throw new IllegalArgumentException("内置组合代号重复 " + t.id);
        }
        require(stationDocs.isEmpty() || library.containsKey("Q"), "尚未载入内置 6502 组合");
        pairs = edits.paired;
        var blockIssues = blockProblems(p);
        if (!blockIssues.isEmpty()) throw blockIssues.getFirst();
        for (String id : plan.incompleteWays) throw problem(id, "经由的转辙机未装齐");
        for (String id : plan.external) {
            var dev = plan.devices.get(id);
            if (dev != null && plan.areaKinds.get(dev.area()) == AreaKind.INTERVAL) continue;
            throw problem(id, "设备由其他图幅管辖");
        }

        for (var id : plan.of(Kind.SIGNAL)) {
            var dev = plan.devices.get(id);
            if (dev == null
                    || plan.external.contains(id)
                    || plan.areaKinds.get(dev.area()) != AreaKind.STATION) continue;
            if (edits.graphs.containsKey(new InterlockingProject.Page(id, "output").id()))
                throw problem(id, "已有手工点灯图，不能自动接管");
        }
        // Validate each managed station end before deriving any departure indication from it.
        for (String id : p.station.ends.keySet()) {
            var end = p.station.ends.get(id);
            if (plan.areaKinds.get(end.area()) != AreaKind.STATION) continue;
            String issue = src.station.problem(id);
            if (!issue.isEmpty()) throw problem(id, issue);
        }
        if (edits.blockCabinet) return;
        for (String id : p.enabledRoutes) {
            var w = plan.ways.get(id);
            if (plan.areaKinds.get(w.area()) != AreaKind.STATION) continue;
            var circuit = p.station.circuitProblem(w);
            if (!circuit.isEmpty()) throw problem(id, circuit);
            String end = p.station.blockedEnd(w);
            if (!end.isEmpty()) {
                throw problem(end, p.name(id) + " 未允许反方向运行。请核对方向或在「查看差异」中移除不办理的进路");
            }
            var departure = p.station.departureProblem(w);
            if (!departure.isEmpty()) throw problem(id, departure);
            var conflict = p.station.pairConflict(w);
            if (!conflict.isEmpty()) throw problem(id, conflict);
        }
        if (p.enabledRoutes.stream().anyMatch(id -> {
            var r = edits.station.routes.get(id);
            return r != null && (!r.followers().isEmpty()
                    || !r.guards().isEmpty() && !p.station.flanks.crossingGuards(plan.ways.get(id))
                            .containsAll(r.guards().keySet()));
        })) {
            for (String code : List.of("DD", "SDF"))
                library.put(code, flankInputs(library.get(code)));
            for (var t : library.values())
                t.roles.replaceAll(
                        (k, r) -> {
                            for (var code : List.of("DD", "SDF"))
                                if (r.template().equals(key("bench/6502-v2/" + code)))
                                    return new Role(
                                            r.id(),
                                            r.name(),
                                            r.kind(),
                                            library.get(code).uuid,
                                            r.x(),
                                            r.y());
                            return r;
                        });
        }
    }

    Problem problem(String id, String reason) {
        return problem(p, id, reason);
    }

    private static Problem problem(InterlockingProject p, String id, String reason) {
        var d = p.plan.devices.get(id);
        if (d == null) return new Problem("", reason);
        var pt = d.point();
        var loc =
                pt == null
                        ? ""
                        : String.format(Locale.ROOT, " (%.1f, %.1f, %.1f)", pt.x, pt.y, pt.z);
        return new Problem(id, p.name(id) + loc + " · " + reason);
    }

    private SwitchZone zoneOf(String id) {
        var found = zoneByDevice.get(id);
        if (found != null) return found;
        for (var z : currentZones)
            if (z.points().contains(id) || z.signals().contains(id) || z.tracks().contains(id))
                return z;

        throw problem(id, "未找到所属岔区");
    }

    private String deviceArea(String id) {
        var d = plan.devices.get(id);
        return d == null ? "" : d.area();
    }

    private boolean isTowardOuter(SwitchZone sz, String id, Leg leg) {
        var site = plan.sites.get(id);
        if (site == null) return false;
        var ends = plan.ends.get(leg.span());
        if (ends == null) return false;
        if (stockTracks.contains(plan.spans.get(leg.span()).track())) return false;
        String next = site.equals(ends.a()) ? ends.b() : ends.a();
        int dsHere = sz.distStock(site), dsNext = sz.distStock(next);
        if (dsNext != dsHere) return dsNext > dsHere;
        int doHere = sz.distOuter(site), doNext = sz.distOuter(next);
        if (doNext != doHere) return doNext < doHere;
        int diffHere = doHere - dsHere, diffNext = doNext - dsNext;
        if (diffNext != diffHere) return diffNext < diffHere;
        return (leg.toward().dot(localAxis) > u(id)) == (u(id) > currentStockMeanX);
    }

    private void computeLocalFrame(String areaId) {
        var areaStockTracks = new HashSet<String>();
        for (var d : plan.devices.values())
            if (d.kind() == Kind.STOCK && areaId.equals(d.area()))
                areaStockTracks.addAll(plan.members.getOrDefault(d.id(), List.of()));
        Vec3 best = Vec3.ZERO;
        double bestLen = 0;
        for (var span : plan.spans.values()) {
            if (!areaId.equals(span.area()) || span.line().size() < 2) continue;
            if (!areaStockTracks.isEmpty() && !areaStockTracks.contains(span.track())) continue;
            var delta = span.line().getLast().subtract(span.line().getFirst());
            double len = delta.length();
            if (len > bestLen) {
                bestLen = len;
                best = delta;
            }
        }
        if (bestLen <= 1e-6) {
            for (var span : plan.spans.values()) {
                if (!areaId.equals(span.area()) || span.line().size() < 2) continue;
                var delta = span.line().getLast().subtract(span.line().getFirst());
                double len = delta.length();
                if (len > bestLen) {
                    bestLen = len;
                    best = delta;
                }
            }
        }
        if (bestLen > 1e-6) {
            var n = best.normalize();
            if (Math.abs(n.x) >= Math.abs(n.z) ? n.x < 0 : n.z < 0) n = n.scale(-1);
            localAxis = n;
        } else {
            localAxis = new Vec3(1, 0, 0);
        }
        localNormal = new Vec3(-localAxis.z, 0, localAxis.x);
    }

    private double computeStockMeanX(String areaId) {
        double sum = 0;
        int count = 0;
        for (var d : plan.devices.values()) {
            if (d.kind() == Kind.STOCK && areaId.equals(d.area()) && d.point() != null) {
                sum += d.point().dot(localAxis);
                count++;
            }
        }
        if (count > 0) return sum / count;
        for (var d : plan.devices.values()) {
            if (areaId.equals(d.area()) && d.point() != null) {
                sum += d.point().dot(localAxis);
                count++;
            }
        }
        return count == 0 ? 0 : sum / count;
    }

    String gate(String id) {
        return plan.signals.get(id).number();
    }

    private String point(String id) {
        return p.name(id).replaceFirst("号岔$", "");
    }

    private CombinationTemplate flankInputs(CombinationTemplate source) {
        var t = source.copy();
        t.uuid = key(t.uuid + "/flank");
        for (var pin : List.of("D", "R", "Lock")) {
            String input = "protect" + pin;
            t.inputs.put(
                    "self/#" + input,
                    new Input(
                            input,
                            switch (pin) {
                                case "D" -> "进路外定位";
                                case "R" -> "进路外反位";
                                default -> "防护锁闭";
                            },
                            false,
                            false,
                            false));
            String graphKey =
                    switch (pin) {
                        case "Lock" -> "self/@lock";
                        default -> {
                            String localKey =
                                    "self/@" + pin.toLowerCase(Locale.ROOT) + "Local";
                            yield t.graphs.containsKey(localKey) ? localKey : "self/@" + pin;
                        }
                    };
            var g = t.graphs.get(graphKey);
            var result = g.output();
            var previous = g.get(result.sources.getFirst());
            var read = g.add(LogicGraph.Op.READ, "self", "#" + input, previous.x, previous.y + 150);
            var or = g.add(LogicGraph.Op.OR, "", "", previous.x + 220, previous.y + 60);
            g.wire(previous.id, or, 0);
            g.wire(read.id, or, 1);
            g.wire(or.id, result, 0);
            result.x = or.x + 205;
        }
        return t;
    }

    // 王秉文《6502 电气集中工程设计》图 7-18. Only interrupt the selected arm
    // on line 8. The SDZ may be transposed, so look up its physical drive.
    private CombinationTemplate clearanceContacts(CombinationTemplate source, String point) {
        var t = source;
        for (boolean normal : List.of(true, false)) {
            if (clearance.forArm(point, normal) == null) continue;
            if (t == source) t = source.copy();
            String input = normal ? "clearD" : "clearR";
            t.uuid = key(t.uuid + "/" + input);
            t.inputs.put("self/#" + input, new Input(input,
                    (normal ? "定位" : "反位") + "超限绝缘检查", true, false, false));
            String pin = normal ? "B:08" : "C:08";
            var circuit = t.board.circuits.get("十五线");
            var lead = one(circuit.wires.stream()
                    .filter(w -> pin.equals(w.a()) || pin.equals(w.b())).toList(), "8 线岔后接点");
            require(!lead.contact(), "8 线岔后已有控制接点");
            var proof = circuit.logic.add(LogicGraph.Op.READ, SELF, "#" + input, 0, 0);
            circuit.wires.set(circuit.wires.indexOf(lead),
                    new CircuitBoard.Wire(lead.a(), lead.b(), proof.id, false));
        }
        return t;
    }

    private CombinationTemplate adaptTurnout(
            CombinationTemplate source, boolean toeInner, boolean mainReverse) {
        if (!toeInner && !mainReverse) return source;
        var t = source.copy();
        t.uuid = key(t.uuid + (toeInner ? "/inner" : "") + (mainReverse ? "/rev" : ""));
        if (toeInner) {
            var c15 = t.board.circuits.get("十五线");
            if (t.id.equals("DD")) {
                c15.wires.removeIf(
                        w ->
                                w.a().endsWith(":01")
                                        || w.a().endsWith(":02")
                                        || w.a().endsWith(":03")
                                        || w.a().endsWith(":04")
                                        || w.b().endsWith(":01")
                                        || w.b().endsWith(":02")
                                        || w.b().endsWith(":03")
                                        || w.b().endsWith(":04"));
                c15.feeds.clear();
                for (var num : List.of("02", "04")) {
                    c15.wires.add(new CircuitBoard.Wire("A:" + num, "B:" + num, 0, false));
                    c15.wires.add(new CircuitBoard.Wire("A:" + num, "C:" + num, 0, false));
                }
                for (int idx = 0; idx < 2; idx++) {
                    String num = idx == 0 ? "01" : "03";
                    String pid = c15.point(152, 90 + idx * 160);
                    c15.wires.add(new CircuitBoard.Wire("A:" + num, pid, 0, false));
                    var rb = c15.logic.add(LogicGraph.Op.READ, SELF, "%十五线:B:" + num, 0, 0);
                    var rc = c15.logic.add(LogicGraph.Op.READ, SELF, "%十五线:C:" + num, 0, 0);
                    var or = c15.logic.add(LogicGraph.Op.OR, "", "", 0, 0);
                    c15.logic.wire(rb.id, or, 0);
                    c15.logic.wire(rc.id, or, 1);
                    c15.feeds.add(new CircuitBoard.Feed(pid, or.id));
                }
                for (var legName : List.of("self/@legB", "self/@legC")) {
                    var lg = t.graphs.get(legName);
                    if (lg == null) continue;
                    for (var n : lg.nodes) {
                        if (n.op != LogicGraph.Op.READ) continue;
                        if (n.port.endsWith(":02"))
                            n.port = n.port.substring(0, n.port.length() - 3) + ":01";
                        else if (n.port.endsWith(":04"))
                            n.port = n.port.substring(0, n.port.length() - 3) + ":03";
                    }
                }
            } else if (t.id.equals("SDZ1") || t.id.equals("SDZ2")) {
                String odd = t.id.equals("SDZ1") ? "01" : "03";
                String even = t.id.equals("SDZ1") ? "02" : "04";
                c15.wires.removeIf(
                        w ->
                                w.a().endsWith(":" + odd)
                                        || w.a().endsWith(":" + even)
                                        || w.b().endsWith(":" + odd)
                                        || w.b().endsWith(":" + even));
                c15.feeds.clear();
                var fcjRead = c15.logic.add(LogicGraph.Op.READ, SELF, "@FCJContact", 0, 0);
                var fcjNot = c15.logic.add(LogicGraph.Op.NOT, "", "", 0, 0);
                c15.logic.wire(fcjRead.id, fcjNot, 0);
                c15.wires.add(new CircuitBoard.Wire("A:" + even, "B:" + even, fcjNot.id, false));
                c15.wires.add(new CircuitBoard.Wire("A:" + even, "C:" + even, 0, false));
                String pid = c15.point(152, 90);
                c15.wires.add(new CircuitBoard.Wire("A:" + odd, pid, 0, false));
                var rc = c15.logic.add(LogicGraph.Op.READ, SELF, "%十五线:C:" + odd, 0, 0);
                var rb = c15.logic.add(LogicGraph.Op.READ, SELF, "%十五线:B:" + odd, 0, 0);
                var and = c15.logic.add(LogicGraph.Op.AND, "", "", 0, 0);
                c15.logic.wire(rb.id, and, 0);
                c15.logic.wire(fcjNot.id, and, 1);
                var or = c15.logic.add(LogicGraph.Op.OR, "", "", 0, 0);
                c15.logic.wire(rc.id, or, 0);
                c15.logic.wire(and.id, or, 1);
                c15.feeds.add(new CircuitBoard.Feed(pid, or.id));
            }
        }
        if (mainReverse) {
            var cq = t.board.circuits.get("区段接点");
            cq.wires.removeIf(
                    w ->
                            w.a().endsWith(":straight")
                                    || w.a().endsWith(":directExit")
                                    || w.b().endsWith(":straight")
                                    || w.b().endsWith(":directExit"));
            var rCtrl = cq.logic.add(LogicGraph.Op.READ, SELF, "@Rpos", 0, 0);
            cq.wires.add(new CircuitBoard.Wire("A:straight", "C:straight", rCtrl.id, false));
            cq.wires.add(new CircuitBoard.Wire("A:directExit", "C:directExit", rCtrl.id, false));
        }
        return t;
    }

    // A buffer stop has no opposing buttons, route or through exit. Terminate
    // their contacts at rest without inventing a second signal or a second F.
    private CombinationTemplate stub(String code, String name) {
        var t = library.get(code).copy();
        t.uuid = key(t.uuid + "/stub");
        String ref = slot(t, name);
        t.searches.remove(ref);
        t.opposite.remove(ref);
        t.roles.remove(ref);
        t.interfaces.remove(ref);
        for (var graph : t.graphs.values())
            graph.nodes.replaceAll(
                    n -> {
                        if (n.op != LogicGraph.Op.READ || !ref.equals(n.target)) return n;
                        return new LogicGraph.Node(
                                n.id,
                                "@ZCJ".equals(n.port) ? LogicGraph.Op.TRUE : LogicGraph.Op.FALSE,
                                "",
                                "",
                                n.x,
                                n.y);
                    });
        return t;
    }

    private String box(String code, String name, String... links) {
        return box(library.get(code), code, name, links);
    }

    private String box(CombinationTemplate t, String code, String name, String... links) {
        // The same role at the same surveyed device keeps its identity across a new proposal.
        String owner = currentArea + "/" + current + "/" + code;
        String key = InterlockingPlan.key("6502/" + owner);
        if (edits.instances.containsKey(key)) {
            var sources = Arrays.toString(links);
            key = InterlockingPlan.key("6502/" + owner + "/" + sources);
            require(!edits.instances.containsKey(key), "标准组合来源不唯一 " + name);
        }
        return boxWithId(key, t, code, name, links);
    }

    private String boxWithId(String id, CombinationTemplate t, String code, String name, String... links) {
        require(t != null, "缺少内置组合 " + code);
        if (links.length > 1
                && lenses.containsKey(links[1])
                && (links[0].equals("host") || links[0].equals("signal")))
            t = lenses.get(links[1]).adapt(t, slot(t, links[0]), aspects.getOrDefault(links[1], 4));
        var args = new LinkedHashMap<String, Link>();
        for (var k : t.roles.keySet()) args.put(k, Link.pending());
        for (int i = 0; i < links.length; i += 2) {
            String slot = slot(t, links[i]);
            args.put(
                    slot,
                    new Link(
                            Objects.requireNonNull(links[i + 1], links[i]),
                            !slot.equals(t.master)));
        }
        if (!p.edits.templates.containsKey(t.uuid)) p.edits.templates.put(t.uuid, t.copy());
        p.edits.instances.put(id, new Instance(t.uuid, args));
        p.edits.groups.put(
                id, new InterlockingProject.Group(Kind.COMBINATION, name, new LinkedHashSet<>()));
        return id;
    }

    private String slot(CombinationTemplate t, String name) {
        return t.roles.entrySet().stream()
                .filter(a -> a.getValue().id().equals(name))
                .findFirst()
                .orElseThrow()
                .getKey();
    }

    private String role(String id, String s) {
        return slot(p.edits.templates.get(p.edits.instances.get(id).template()), s);
    }

    private void pair(String owner, String name, String other) {
        p.edits.instances.get(owner).children().put(role(owner, name), new Link(other, true));
    }

    private void enable(String owner, String name, String pin) {
        options.add(
                () -> {
                    var page = new InterlockingProject.Page(owner, binding(role(owner, name)));
                    var g = p.graph(page);
                    var out = g.output();
                    int n = out.bindings.indexOf("#" + pin);
                    var old = g.get(out.sources.get(n));
                    require(old.op == LogicGraph.Op.FALSE, pin);
                    g.remove(old);
                    g.wire(g.add(LogicGraph.Op.TRUE, "", "", old.x, old.y).id, out, n);
                    p.edits.graphs.put(page.id(), g);
                });
    }

    private void mount(String owner, String host, String span, String branch, Leg... order) {
        var site = p.bus.site(host, span);
        var m = new StationBus.Mount(host, site);
        var t = p.edits.templates.get(p.edits.instances.get(owner).template());
        m.leg = p.bus.topology.placement(site, t.board.terminals.size(), branch);
        p.edits.buses.get(currentBus).children.put(owner, m);
        var ends =
                order.length == 0
                        ? p.bus.topology.directions(m)
                        : Arrays.stream(order).map(Leg::id).toList();
        for (int i = 0; i < ends.size(); i++) m.bind(String.valueOf((char) ('A' + i)), ends.get(i));
    }

    private List<Leg> legs(String id) {
        return List.copyOf(p.bus.topology.legs(plan.sites.get(id)).values());
    }

    private String track(Leg l) {
        return plan.spans.get(l.span()).track();
    }

    private Arms classify(String id) {
        var f = p.station.flanks.forks.get(id);
        if (f == null) throw problem(id, "此处有 " + legs(id).size() + " 个轨道端，标准道岔组合需要一尖两尾");
        return new Arms(f.toe(), f.normal(), f.reverse());
    }

    private void inferForks() {
        for (var id : plan.of(Kind.POINTS)) {
            if (!currentArea.equals(deviceArea(id))) continue;
            current = id;
            var a = classify(id);
            forks.put(id, a);
            var z = track(a.toe);
            if (!z.equals(track(a.normal)) || !z.equals(track(a.reverse)))
                throw problem(id, "岔心存在绝缘分界");
            zone.put(id, z);
        }
        for (var id : forks.keySet()) {
            if (pairs.containsKey(id)) {
                var peer = pairs.get(id);
                if (!forks.containsKey(peer)
                        || !id.equals(pairs.get(peer))
                        || !deviceArea(id).equals(deviceArea(peer))
                        || !zoneOf(id).id().equals(zoneOf(peer).id()))
                    throw problem(id, "双动道岔配对不完整或跨岔区");
                continue;
            }
        }
        current = "";
    }

    private Set<String> common(String track) {
        Set<String> spans = new LinkedHashSet<>();
        plan.spans.forEach(
                (id, s) -> {
                    if (track.equals(s.track())) spans.add(id);
                });
        for (var w : plan.ways.values()) if (w.tracks().contains(track)) spans.retainAll(w.spans());
        return spans;
    }

    private void infer() {
        for (var id : plan.of(Kind.STOCK)) {
            if (!currentArea.equals(deviceArea(id))) continue;
            current = id;
            var track = one(plan.members.getOrDefault(id, List.of()), "股道必须落在一个绝缘区段内，实际区段数");
            stockTracks.add(track);
            var exit = p.station.stockSignals(id);
            require(
                    exit.size() == 1
                                    && plan.ways.values().stream()
                                            .anyMatch(
                                                    w ->
                                                            plan.signals.get(w.from()).entry()
                                                                    && w.to().equals(
                                                                                    exit.getFirst())
                                                                    && w.tracks()
                                                                            .getLast()
                                                                            .equals(track))
                            || exit.size() == 2
                                    && !plan.sites
                                            .get(exit.getFirst())
                                            .equals(plan.sites.get(exit.getLast()))
                                    && plan.directions
                                                    .get(exit.getFirst())
                                                    .dot(plan.directions.get(exit.getLast()))
                                            < 0,
                    "股道两端");
            byStock.put(track, exit);
            for (var x : exit) require(stockByExit.put(x, track) == null, "多股共用出站");
        }
        for (var g : plan.of(Kind.SIGNAL)) {
            if (!currentArea.equals(deviceArea(g)) || plan.external.contains(g)) continue;
            current = g;
            lenses.put(g, SignalLamps6502.resolve(plan.signals.get(g), p.lamps(g)));
            if (plan.signals.get(g).kind() == SHUNT) {
                continue;
            }
            if (plan.signals.get(g).kind() == EXIT) {
                require(stockByExit.containsKey(g), "孤立出站");
                continue;
            }
            require(
                    plan.signals.get(g).entry() && legs(g).size() == 1,
                    "进站信号机需要在站场边界，当前轨道端数 " + legs(g).size());
            var candidates =
                    plan.ways.values().stream()
                            .filter(
                                    w ->
                                            currentArea.equals(w.area())
                                                    && w.from().equals(g)
                                                    && stockByExit.containsKey(w.to()))
                            .toList();
            var far = best(g, candidates, "未找到通往股道的接车径路");
            through.put(g, far);
            candidates.stream()
                    .filter(w -> w.to().equals(far))
                    .min(Comparator.comparingInt(this::reverses))
                    .ifPresent(
                            mainWay ->
                                    mainWay.points()
                                            .forEach(
                                                    (pt, pos) -> {
                                                        if (!p.normal(pt).equals(pos))
                                                            mainReversePoints.add(pt);
                                                    }));
        }
        inferDirections();
        current = "";
    }

    int reverses(Way w) {
        return (int)
                w.points().entrySet().stream()
                        .filter(a -> !p.normal(a.getKey()).equals(a.getValue()))
                        .count();
    }

    private String best(String id, List<Way> ways, String missing) {
        var count =
                ways.stream()
                        .mapToInt(this::reverses)
                        .min()
                        .orElseThrow(() -> problem(id, missing));
        var options =
                ways.stream().filter(w -> reverses(w) == count).map(Way::to).distinct().toList();
        if (options.size() != 1)
            throw problem(id, "无法区分主方向 " + options.stream().map(this::gate).toList() + "，请核对道岔定位");
        return options.getFirst();
    }

    // An outlet YX is shared by the whole throat. Never let the last head win.
    private void inferDirections() {
        var departures = new Departure6502(p, currentArea);
        Map<String, String> primary = new HashMap<>(), alternate = new HashMap<>();
        for (String s : stockByExit.keySet()) {
            current = s;
            var ways = departures.ways(s);
            var display = departures.classify(s, ways);
            aspects.put(s, display.aspects());
            var outlets = display.outlets();
            if (display.dual()) dual.add(s);
            for (var out : ways.stream().map(Way::to).distinct().toList()) {
                // A normal exit may intentionally have no white light. Prove the
                // exit with its own route conditions, never by the absence of light.
                String label =
                        display.reverse().contains(out)
                                ? "反方向发车 · "
                                : outlets.contains(out) ? "进路表示 · " : "发车口 · ";
                indications.add(
                        new StationWiring6502.Indication(
                                s,
                                out,
                                label + gate(out),
                                outlets.contains(out),
                                ways.stream().filter(w -> w.to().equals(out)).toList()));
                if (!display.dual()) continue;
                boolean second = display.alternate().contains(out);
                String conflict = (second ? primary : alternate).get(out);
                if (conflict != null)
                    throw problem(
                            s,
                            gate(conflict) + " 和 " + gate(s) + " 对发车口 " + gate(out) + " 的主次接法冲突");
                (second ? alternate : primary).put(out, s);
            }
        }
        secondary.addAll(alternate.keySet());
    }

    private void sections() {
        var all = new LinkedHashSet<String>();
        for (var z : plan.of(Kind.TRACK))
            if (currentArea.equals(deviceArea(z))) all.add(z);
        all.removeAll(byStock.keySet());
        for (var z : all) {
            current = z;
            var points = zone.keySet().stream().filter(d -> zone.get(d).equals(z)).toList();
            String loc;
            var spans = common(z);
            // Put Q between the two SDZs on each unsplit side of a scissors
            // crossover. The opposite side can have one Q or two (figs. 6-7/8).
            if (points.size() == 2 && points.getLast().equals(
                    p.station.flanks.transposedWith(points.getFirst()))) {
                String a = points.getFirst(), b = points.getLast();
                loc = forks.get(a).normal.span();
                swap.put(a, b);
                swap.put(b, a);
            } else if (points.size() == 1) {
                loc = forks.get(points.getFirst()).toe.span();
                require(spans.contains(loc), "岔前未覆盖所有进路");
            } else {
                require(!spans.isEmpty(), "区段没有所有进路共用的轨道，无法将区段组合换位");
                loc = spans.iterator().next();
            }
            var sz = zoneOf(points.isEmpty() ? z : points.getFirst());
            var id =
                    box(
                            "Q",
                            "Q " + p.name(z),
                            "host",
                            z,
                            "F",
                            f.get(sz.id()),
                            "panel",
                            power.get(sz.id()));
            mount(id, z, loc, "");
            q.put(z, id);
        }
        // Only a real transposition selects and locks the diagonal guard on
        // this route. With both straights divided neither SDZ is in that path.
        for (String id : p.enabledRoutes) {
            var way = plan.ways.get(id);
            if (way.block() || !currentArea.equals(way.area())) continue;
            for (String guard : p.station.flanks.crossingGuards(way)) {
                if (!swap.containsKey(guard) && !swap.containsKey(pairs.get(guard)))
                    throw problem(id, "交叉渡线无共用 Q 组合，无法换位防护 "
                            + p.name(guard) + "，请核对绝缘节分段或手工配线");
            }
        }
        for (var j : plan.of(Kind.JOINT)) {
            if (!currentArea.equals(deviceArea(j))) continue;
            current = j;
            var sides = legs(j);
            if (sides.size() == 2
                    && !track(sides.getFirst()).equals(track(sides.getLast()))
                    && sides.stream().allMatch(l -> q.containsKey(track(l))))
                mount(box("INDICATION_BREAK", "光带分界 " + p.name(j)), j, "", "");
        }
    }

    private double u(String k) {
        return plan.devices.get(k).point().dot(localAxis);
    }

    private double v(String k) {
        return plan.devices.get(k).point().dot(localNormal);
    }

    private void blades() {
        for (var k : forks.keySet()) {
            current = k;
            var a = forks.get(k);
            var sz = zoneOf(k);
            String code = pairs.containsKey(k) ? "SDF" : "DD";
            boolean ddInner = code.equals("DD") && !isTowardOuter(sz, k, a.toe);
            boolean ddMainRev = code.equals("DD") && mainReversePoints.contains(k);
            var tmpl =
                    code.equals("DD")
                            ? adaptTurnout(library.get(code), ddInner, ddMainRev)
                            : library.get(code);
            if (code.equals("DD")) tmpl = clearanceContacts(tmpl, k);
            String id =
                    box(
                            tmpl,
                            code,
                            code + " " + point(k),
                            "host",
                            k,
                            "Q",
                            q.get(zone.get(k)),
                            "F",
                            f.get(sz.id()),
                            "alarm",
                            power.get(sz.id()));
            branchControl.put(k, id);
            if (code.equals("DD")) mount(id, k, "", "", a.toe, a.normal, a.reverse);
            else {
                // In a transposed pair keep its shared Q between the two SDZs.
                boolean outer = isTowardOuter(sz, k, a.toe);
                var out = swap.containsKey(k) || outer ? a.toe : a.normal;
                mount(id, k, "", out.id());
            }
        }
        for (var k : forks.keySet())
            if (pairs.containsKey(k)) {
                var other = pairs.get(k);
                current = k;
                String control = branchControl.get(k);
                pair(control, "other", branchControl.get(other));
                if (u(k) < u(other)) enable(control, "other", "repeat");
                current = k;
                var a = forks.get(k);
                var sz = zoneOf(k);
                var target = swap.getOrDefault(k, k);
                var peer = pairs.get(target);
                var code = (u(peer) - u(target)) * (v(peer) - v(target)) < 0 ? "SDZ1" : "SDZ2";
                var termA = swap.containsKey(k) ? a.normal : a.toe;
                boolean toeInner = !isTowardOuter(sz, k, termA);
                boolean mainRev = mainReversePoints.contains(target);
                var owner =
                        box(
                                clearanceContacts(adaptTurnout(library.get(code), toeInner, mainRev), target),
                                code,
                                "SDZ " + point(k),
                                "drive",
                                branchControl.get(target));
                if (swap.containsKey(k))
                    mount(owner, k, "", "", a.normal, a.toe, forks.get(target).reverse);
                else mount(owner, k, "", "", a.toe, a.normal, a.reverse);
            }
    }

    private boolean singleShunt(String s) {
        if (legs(s).size() == 1) return false;
        for (var other : plan.signals.keySet()) {
            if (other.equals(s)
                    || !currentArea.equals(deviceArea(other))
                    || plan.external.contains(other)
                    || plan.signals.get(other).kind() != SHUNT) continue;
            if (plan.sites.get(s).equals(plan.sites.get(other))) return false;
            if (plan.directions.get(s).dot(plan.directions.get(other)) >= 0) continue;
            if (legs(s).stream()
                    .anyMatch(
                            a ->
                                    legs(other).stream()
                                            .anyMatch(
                                                    b ->
                                                            track(a).equals(track(b))
                                                                    && !zone.containsValue(
                                                                            track(a)))))
                return false;
        }
        return true;
    }

    private void signals() {
        var banks = new LinkedHashMap<String, List<String>>();
        for (var s : plan.of(Kind.SIGNAL)) {
            if (!currentArea.equals(deviceArea(s)) || plan.external.contains(s)) continue;
            current = s;
            var sz = zoneOf(s);
            var side = sz.id();
            boolean dx = plan.signals.get(s).kind() == SHUNT;
            var l =
                    box(
                            dx ? "DX" : "LXZ",
                            (dx ? "DX " : "LXZ ") + gate(s),
                            "host",
                            s,
                            "power",
                            power.get(side),
                            "F",
                            f.get(side));
            head.put(s, l);
            banks.computeIfAbsent(side + plan.signals.get(s).kind(), k -> new ArrayList<>()).add(s);
            if (dx) {
                shuntLights.put(
                        s, box("SHUNT_LIGHT", "调车点灯 " + gate(s), "signal", s, "DX", l));
                // Terminal A faces the route protected by this signal. Sorting
                // by screen X reverses a signal on the left of a through rail.
                var direction = plan.directions.get(s);
                var allLegs = legs(s);
                var front =
                        one(
                                allLegs.stream()
                                        .filter(a -> a.toward().subtract(a.at()).dot(direction) > 0)
                                        .toList(),
                                "调车信号防护端");
                if (allLegs.size() == 2) {
                    var back =
                            allLegs.getFirst().equals(front)
                                    ? allLegs.getLast()
                                    : allLegs.getFirst();
                    mount(l, s, "", "", front, back);
                } else mount(l, s, "", "");
                boolean inside = isTowardOuter(sz, s, front);
                if (inside) insideShunts.add(l);
                if (singleShunt(s))
                    mount(box("DXF", "DXF " + gate(s), "DX", l, "F", f.get(side)), s, "", "");
            } else {
                mount(l, s, "", "");
            }
            if (stockByExit.containsKey(s)) {
                var throatLeg =
                        one(
                                legs(s).stream()
                                        .filter(t -> !track(t).equals(stockByExit.get(s)))
                                        .toList(),
                                "出站岔侧");
                p.edits.buses.get(currentBus).children.get(l).bind("A", throatLeg.id());
            }
        }
        for (var bank : banks.values())
            for (int i = 0; i < bank.size(); i++)
                for (int j = 0; j < i; j++) {
                    var a = bank.get(j);
                    var b = bank.get(i);
                    if (plan.signals.get(a).kind() == SHUNT
                            && !plan.sites.get(a).equals(plan.sites.get(b))
                            && !(plan.directions.get(a).dot(plan.directions.get(b)) > 0
                                    && !singleShunt(a)
                                    && !singleShunt(b))) continue;
                    box(
                            "KEY_CHECK",
                            "按钮互斥 " + gate(a) + " · " + gate(b),
                            "first",
                            head.get(a),
                            "second",
                            head.get(b),
                            "F",
                            f.get(zoneOf(a).id()));
                }
        for (var s : through.keySet()) {
            current = s;
            var fId = f.get(zoneOf(s).id());
            boolean deadEnd = byStock.get(stockByExit.get(through.get(s))).size() == 1;
            String y =
                    deadEnd
                            ? box(
                                    stub("YX", "through"),
                                    "YX",
                                    "YX " + gate(s),
                                    "host",
                                    s,
                                    "main",
                                    head.get(s),
                                    "F",
                                    fId)
                            : box(
                                    "YX",
                                    "YX " + gate(s),
                                    "host",
                                    s,
                                    "main",
                                    head.get(s),
                                    "F",
                                    fId,
                                    "through",
                                    head.get(through.get(s)));
            mount(y, s, "", "");
            var light =
                    box("ENTRY_LIGHT", "进站点灯 " + gate(s), "signal", s, "LXZ", head.get(s), "YX", y);
            if (secondary.contains(s)) enable(light, "YX", "secondary");
            if (stockLeftByF.getOrDefault(fId, false)) enable(y, "F", "stockLeft");
        }
        for (var s : stockByExit.keySet()) {
            current = s;
            var z = stockByExit.get(s);
            var code = dual.contains(s) ? "2LXF" : "1LXF";
            var id =
                    box(
                            byStock.get(z).size() == 1 ? stub(code, "opposite") : library.get(code),
                            code,
                            code + " " + gate(s),
                            "host",
                            s,
                            "main",
                            head.get(s),
                            "F",
                            f.get(zoneOf(s).id()),
                            "stock",
                            z);
            aux.put(s, id);
            mount(id, s, "", "");
            var l = box("L", "L " + gate(s), "main", head.get(s));
            if (dual.contains(s))
                box(
                        "DUAL_LIGHT",
                        "出站点灯 " + gate(s),
                        "signal",
                        s,
                        "LXZ",
                        head.get(s),
                        "L",
                        l,
                        "aux",
                        id);
            else box("EXIT_LIGHT", "出站点灯 " + gate(s), "signal", s, "LXZ", head.get(s), "L", l);
        }
        for (var halves : byStock.values())
            if (halves.size() == 2)
                for (int j = 0; j < 2; j++)
                    pair(aux.get(halves.get(j)), "opposite", aux.get(halves.get(1 - j)));
    }

    static Map<String, Td5Layout.BlockKind> blockModes(InterlockingProject p, String area) {
        var modes = new LinkedHashMap<String, Td5Layout.BlockKind>();
        for (var e : p.station.ends.values()) {
            if (!area.equals(e.area()) || !p.station.manages(area)) continue;
            var a = p.station.profile(e.gate());
            if (a.directionCircuit()) {
                modes.put(e.gate(), a.reverseDeparture()
                        ? Td5Layout.BlockKind.REVERSE : Td5Layout.BlockKind.DIRECTION);
                continue;
            }
            if (!a.outside()) continue;
            var kind =
                    a.equipment() == StationDesign.BlockEquipment.D64
                            ? a.automaticRequest()
                                    ? Td5Layout.BlockKind.STATION
                                    : a.axle()
                                            ? Td5Layout.BlockKind.D64_AUX
                                            : Td5Layout.BlockKind.SEMI
                            : a.use() == StationDesign.Use.OUT
                                    ? a.axle()
                                            ? Td5Layout.BlockKind.FB_MONITOR
                                            : Td5Layout.BlockKind.FB
                                    : a.axle()
                                            ? Td5Layout.BlockKind.JB_MONITOR
                                            : Td5Layout.BlockKind.JB;
            modes.put(e.gate(), kind);
        }
        return modes;
    }

    /** Produce a separate indoor print without modifying the CBI engineering document. */
    static InterlockingProject blockCabinet(InterlockingProject source, Collection<Pack> standard) {
        var edits = new InterlockingProject.Edits();
        edits.blockCabinet = true;
        var station = source.edits.station.copy();
        edits.station.managedAreas.addAll(station.managedAreas);
        edits.station.routes = station.routes;
        edits.station.profiles.putAll(station.profiles);
        edits.station.lines.putAll(station.lines);
        edits.station.names.putAll(station.names);
        edits.station.singles.addAll(station.singles);
        edits.station.safetyTracks.addAll(station.safetyTracks);
        edits.station.baseline.putAll(station.baseline);
        edits.paired.putAll(source.edits.paired);
        edits.normal.putAll(source.edits.normal);
        edits.frog.putAll(source.edits.frog);
        var job = new Station6502(new InterlockingProject(source.sheets, edits), standard);
        var modes = new LinkedHashMap<String, Td5Layout.BlockKind>();
        for (var sheet : job.stationDocs)
            modes.putAll(blockModes(job.p, sheet.id().toString()));
        modes.values().removeIf(Td5Layout.BlockKind::direction);
        require(!modes.isEmpty(), "请选择采用 64D 的本站站口");
        require(modes.values().stream().allMatch(Td5Layout.BlockKind::d64),
                "纯 CBI 闭塞柜暂不支持 64F，请使用原 6502 组合架");
        var units = job.blockUnits(modes);
        job.p.rebuild();
        StationWiring6502.cabinet(job.p, units);
        job.p.rebuild();
        return job.p;
    }

    private Map<String, StationWiring6502.BlockUnit> blockUnits(Map<String, Td5Layout.BlockKind> modes) {
        var blockUnits = new LinkedHashMap<String, StationWiring6502.BlockUnit>();
        for (var entry : modes.entrySet()) {
            String g = entry.getKey();
            current = g;
            var kind = entry.getValue();
            if (kind.direction()) continue;
            String label = plan.signals.get(g).withDirection(gate(g));
            String primary, secondary = "", b3 = "", axle = "";
            if (kind.d64()) {
                primary = box("64D_B1", "64D B1 " + label);
                secondary = box("64D_B2", "64D B2 " + label);
                pair(primary, "B2", secondary);
                pair(secondary, "B1", primary);
                if (kind == Td5Layout.BlockKind.STATION)
                    b3 = box("64D_B3", "64D B3 " + label);
            } else {
                String part = kind.send() ? "FB" : "JB";
                primary = box("64F_" + part, "64F " + part + " " + label);
            }
            if (kind.axle()) axle = box("JZ", "计轴柜 " + label);
            blockUnits.put(
                    g, new StationWiring6502.BlockUnit(kind, primary, secondary, b3, axle));
        }
        return blockUnits;
    }

    private void build() {
        boolean multiStation = stationDocs.size() > 1;
        for (var sheet : stationDocs) {
            currentArea = sheet.id().toString();
            var existing = new HashSet<>(edits.instances.keySet());
            existing.addAll(edits.groups.keySet());
            existing.addAll(edits.buses.keySet());
            computeLocalFrame(currentArea);
            currentStockMeanX = computeStockMeanX(currentArea);
            currentZones =
                    SwitchZones.decompose(
                            plan,
                            currentArea,
                            multiStation ? sheet.name() : "",
                            pt -> pt.dot(localAxis));
            zoneByDevice.clear();
            for (var sz : currentZones) {
                for (var pt : sz.points()) zoneByDevice.put(pt, sz);
                for (var sig : sz.signals()) zoneByDevice.put(sig, sz);
                for (var trk : sz.tracks()) zoneByDevice.putIfAbsent(trk, sz);
            }
            aspects.clear();
            lenses.clear();
            indications.clear();
            insideShunts.clear();
            mainReversePoints.clear();
            shuntLights.clear();
            dual.clear();
            secondary.clear();
            options.clear();
            zone.clear();
            q.clear();
            swap.clear();
            branchControl.clear();
            stockByExit.clear();
            aux.clear();
            head.clear();
            through.clear();
            f.clear();
            power.clear();
            zoneByF.clear();
            stockLeftByF.clear();
            stockTracks.clear();
            forks.clear();
            byStock.clear();

            inferForks();
            infer();
            var previous = edits.panels.get(currentArea);
            var modes = blockModes(p, currentArea);
            panel = Td5Layout.generate(sheet, plan, edits.names, pairs, previous, modes);
            edits.panels.put(panel.area(), panel);
            currentBus = p.bus.create(InterlockingPlan.key("6502/" + currentArea + "/assembly"), sheet.name());
            if (firstBus.isEmpty()) firstBus = currentBus;
            edits.buses
                    .get(currentBus)
                    .bundle("区段接点", library.get("Q").board.circuits.get("区段接点").fields);
            for (var sz : currentZones) {
                current = sz.id();
                var pId = box("DY", "DY " + sz.name());
                var fId = boxWithId(InterlockingPlan.key(sz.id() + "/F"), library.get("F"), "F", sz.name(), "power", pId);
                power.put(sz.id(), pId);
                f.put(sz.id(), fId);
                zoneByF.put(fId, sz);
                stockLeftByF.put(fId, SwitchZones.stockLeft(sz, plan, pt -> pt.dot(localAxis)));
            }
            sections();
            blades();
            signals();
            var blockUnits = blockUnits(modes);
            p.rebuild();
            current = "";
            options.forEach(Runnable::run);
            StationWiring6502.connect(
                    p,
                    panel,
                    zoneByF,
                    stockLeftByF,
                    stockByExit,
                    indications,
                    insideShunts,
                    shuntLights,
                    blockUnits,
                    clearance);
            for (var generated : List.of(edits.instances.keySet(), edits.groups.keySet(), edits.buses.keySet()))
                for (var id : generated)
                    if (!existing.contains(id)) edits.generatedAreas.put(id, currentArea);
        }
        if (!stationDocs.isEmpty()) p.rebuild();
    }
}
