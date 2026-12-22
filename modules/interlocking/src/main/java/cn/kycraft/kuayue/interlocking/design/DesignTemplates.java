package cn.kycraft.kuayue.interlocking.design;

import static cn.kycraft.kuayue.interlocking.design.LogicGraph.*;
import static cn.kycraft.kuayue.interlocking.plan.InterlockingPlan.*;

import cn.kycraft.kuayue.interlocking.plan.InterlockingPlan;
import cn.kycraft.kuayue.interlocking.survey.SurveyRails;

import java.util.*;

/** All presets are ordinary, editable nodes. Editing a graph materialises the draft once. */
public final class DesignTemplates {
    private final InterlockingProject project;
    private final InterlockingPlan plan;
    private final String id;
    private final LogicGraph graph;
    private final String member;
    private final Op type;
    private Node output;

    private final Map<String, Node> reads = new HashMap<>();

    private DesignTemplates(InterlockingProject p, InterlockingProject.Page page) {
        project = p;
        plan = p.plan;
        id = page.owner();
        member = page.member();
        type = p.definition(page).type();
        graph = new LogicGraph();
    }

    public static LogicGraph make(InterlockingProject p, InterlockingProject.Page page) {
        var b = new DesignTemplates(p, page);
        b.generate();
        if (b.output == null) b.output = b.add(b.type, b.id, b.member);
        if (b.type == Op.OUTPUT) b.output.outputType = p.edits.outputs.get(page.owner());
        var reachable = new HashSet<Node>();
        reachable.add(b.output);
        for (var n : b.graph.nodes.reversed())
            if (reachable.contains(n))
                for (int pin : n.sources) if (pin != 0) reachable.add(b.graph.get(pin));
        b.graph.nodes.removeIf(n -> !reachable.contains(n));
        b.bundleReads();
        for (var n : List.copyOf(b.graph.nodes))
            if (n.op == Op.READ) StateReader.expand(p, b.graph, n);
        b.arrange();
        return b.graph;
    }

    private Node add(Op op, String target, String port, Node... input) {
        var n = graph.add(op, target, port, 0, 0);
        for (int i = 0; i < input.length; i++) {
            if (i == n.sources.size()) n.addInput();
            n.sources.set(i, input[i].id);
        }
        return n;
    }

    /**
     * Coalesce only template reads with the same source and membership semantics. Preserve pin ids
     * so even an inverted contact retains its own incoming wire. Player-authored pages never pass
     * through this step.
     */
    private void bundleReads() {
        record Source(String target, String range, String combine, StateReader reader) {}
        var sources = new HashMap<Source, Node>();
        for (var it = graph.nodes.iterator(); it.hasNext(); ) {
            var n = it.next();
            if (n.op == Op.RESULT) sources.clear();
            if (n.op != Op.READ) continue;
            n.reader = StateReader.of(project, n);
            if (project.grouped(n) && n.combine.isEmpty())
                n.combine = n.port.equals("空闲") ? "全部" : "任一";
            if (!n.also.isEmpty()) continue;
            var first = sources.putIfAbsent(new Source(n.target, n.range, n.combine, n.reader), n);
            if (first != null) {
                first.extra.put(n.id, n.port);
                it.remove();
            }
        }
    }

    static int height(Node n) {
        return switch (n.op) {
            case READ ->
                    58 + 17 * (n.extra.size() + n.also.size()) + (n.combine.isEmpty() ? 0 : 17);
            case STATE -> 133;
            case CODE -> 55 + 16 * n.rows.size() + 21 * n.ruleGroups().size();
            case LAMP -> 65 + 20 * n.rows.size();
            default -> (n.op.gate() ? 58 : 44) + Math.max(0, n.sources.size() - 1) * 16;
        };
    }

    private void arrange() {
        if (type == Op.CODE
                && graph.nodes.stream().noneMatch(n -> n.op == Op.OR || n.op == Op.FALSE)) {
            int i = 0;
            for (var n : graph.nodes) {
                if (n.op == Op.READ) {
                    n.x = 10;
                    n.y = n.target.equals(id) ? 86 : 260;
                } else if (n.op == Op.AND) {
                    n.x = 188;
                    n.y = 8 + i++ * 80;
                } else {
                    n.x = 355;
                    n.y = 153;
                }
            }
            return;
        }
        var depth = new HashMap<Integer, Integer>();
        int max = 0;
        for (var n : graph.nodes.reversed()) {
            int column = depth.getOrDefault(n.id, 0);
            for (int input : n.sources) {
                if (input == 0) continue;
                depth.merge(graph.get(input).id, column + 1, Math::max);
                max = Math.max(max, column + 1);
            }
        }
        var lower = new int[max + 1];
        for (var n : graph.nodes) {
            int column = max - depth.getOrDefault(n.id, 0);
            int center = 0;
            for (int source : n.sources) if (source != 0) center += graph.get(source).y + 25;
            int offset = n.sources.size() > 1 ? (n.sources.size() - 1) * 7 : 0;
            int y = n.sources.isEmpty() ? 12 : center / n.sources.size() - 25 - offset;
            n.x = 14 + column * 171;
            n.y = Math.max(Math.max(12, y), lower[column]);
            lower[column] = n.y + height(n) + 14;
        }
    }

    private Node read(String target, String port) {
        return reads.computeIfAbsent(target + "/" + port, k -> add(Op.READ, target, port));
    }

    private Node not(Node n) {
        return add(Op.NOT, "", "", n);
    }

    private Node all(Node... nodes) {
        return join(Op.AND, Arrays.asList(nodes));
    }

    private Node join(Op op, List<Node> nodes) {
        if (nodes.isEmpty()) return add(Op.FALSE, "", "");
        return nodes.size() == 1 ? nodes.getFirst() : add(op, "", "", nodes.toArray(Node[]::new));
    }

    private void generate() {
        if (type == Op.OUTPUT) return;
        var obj = project.objects.get(id);
        if (obj == null) return;
        if (member.startsWith("@") || member.startsWith("!")) return;
        if (project.edits.draft != null
                && (obj.kind() == Kind.ROUTE
                        || obj.kind() == Kind.SIGNAL
                        || obj.kind() == Kind.TRACK
                        || obj.kind() == Kind.SIGNAL_SECTION)) return;
        if (project.panelElements.containsKey(id)) {
            if (type == Op.RESULT) result(member, add(Op.FALSE, "", ""));
            return;
        }
        switch (obj.kind()) {
            case SIGNAL -> signal(obj);
            case BLOCK, STOCK, TRACKS -> result("全部空闲", read(id, "空闲"));
            case ROUTES -> result("任一开放", read(id, "开放"));
            case SIGNAL_SECTION -> codes();
            case TRACK -> {
                if (project.partWays.containsKey(id)) release();
                else if (type == Op.STATE) recordSample("占用", member.equals("上拍占用"));
                else codes();
            }
            case ROUTE -> {
                if (member.equals("请求")) {
                    String button = key("button/" + id);
                    var press = all(read(button, "按下"), read(button, "按下已知"), read(button, "已松开"));
                    output = add(Op.STATE, id, member, press, read(id, "分配"));
                } else route(plan.ways.get(id));
            }
            case POINTS -> {
                if (type == Op.POINTS) output = add(type, id, member);
                else
                    result(
                            member,
                            all(
                                    read(id, member.startsWith("定位") ? "定位表示" : "反位表示"),
                                    read(id, "锁闭表示")));
            }
            case AREA -> {
                if (type == Op.RESULT) result("允许办理", not(read(id, "全站封锁")));
            }
            case BUTTON -> recordSample("按下", false);
            default -> {}
        }
    }

    // Ordinary State graphs start unconfirmed. A missing sample clears both proofs.
    private void recordSample(String port, boolean high) {
        var value = read(id, port);
        var set = all(read(id, port + "已知"), high ? value : not(value));
        output = add(Op.STATE, id, member, set, not(set));
    }

    private void result(String name, Node value) {
        if (member.equals(name)) output = add(type, id, member, value);
    }

    private void remember(String name, Node set) {
        if (member.equals(name)) output = add(type, id, member, set, not(read(id, "持有")));
    }

    private final List<Node> lampInputs = new ArrayList<>();
    private final List<String> lampCodes = new ArrayList<>();

    private void lamp(String code, Node value) {
        lampInputs.add(value);
        lampCodes.add(code);
    }

    private void route(Way w) {
        var checks =
                new ArrayList<>(
                        List.of(not(read(w.area(), "全站封锁")), not(read(id, "封锁")), read(id, "请求")));
        for (String port : List.of("空闲", "接收有效", "解锁")) checks.add(allTracks(port));
        for (var point : w.points().keySet()) {
            checks.add(read(point, "解锁表示"));
            checks.add(not(read(point, "操纵受限")));
        }
        String enemies = key("conflicts/" + id);
        if (project.objects.containsKey(enemies)) checks.add(not(read(enemies, "持锁")));
        result("分配条件", join(Op.AND, checks));
        reads.clear();

        var keep =
                new ArrayList<>(
                        List.of(
                                not(read(w.area(), "全站封锁")),
                                not(read(id, "封锁")),
                                not(read(id, "异常"))));
        for (var t : w.tracks()) keep.add(not(read(key("part/" + id + "/" + t), "异常")));
        result("保持条件", join(Op.AND, keep));
        reads.clear();

        var allow =
                new ArrayList<>(
                        List.of(
                                read(id, "分配"),
                                read(id, "保持"),
                                allTracks("接收有效"),
                                allTracks("空闲")));
        if (project.plan.incompleteWays.contains(id)) allow.add(add(Op.FALSE, "", ""));
        for (var t : w.tracks()) allow.add(read(key("part/" + id + "/" + t), "持有"));
        w.points()
                .forEach(
                        (point, arm) -> {
                            allow.add(
                                    read(
                                            point,
                                            arm.equals(project.normal(point)) ? "定位表示" : "反位表示"));
                            allow.add(read(point, "锁闭表示"));
                            allow.add(read(point, "反馈有效"));
                        });
        result("开放条件", join(Op.AND, allow));
    }

    private Node allTracks(String port) {
        var input = add(Op.READ, id, port);
        input.range = "全部经由段";
        input.combine = "全部";
        return input;
    }

    private void release() {
        var w = plan.ways.get(project.partWays.get(id));
        var track = project.partTracks.get(id);
        int i = w.tracks().indexOf(track);
        var own = read(id, "持有");
        var first =
                i == 0
                        ? read(w.id(), "开放")
                        : read(key("part/" + w.id() + "/" + w.tracks().get(i - 1)), "曾驶入");
        var occupied = read(track, "占用");
        var known = read(track, "占用已知");
        var entered = all(occupied, known, read(track, "上拍未占用"));
        remember("曾驶入", all(first, own, entered, read(track, "接收有效")));
        remember("异常", all(own, entered, not(first)));
        var clear =
                all(
                        own,
                        read(id, "曾驶入"),
                        read(track, "空闲"),
                        read(track, "接收有效"),
                        read(track, "上拍占用"),
                        known,
                        not(occupied));
        remember("曾出清", clear);
        var next =
                i + 1 < w.tracks().size()
                        ? read(key("part/" + w.id() + "/" + w.tracks().get(i + 1)), "曾驶入")
                        : read(w.id(), "正常驶入");
        var conditions =
                new ArrayList<>(
                        List.of(
                                own,
                                read(id, "曾驶入"),
                                read(id, "曾出清"),
                                read(track, "空闲"),
                                read(track, "接收有效"),
                                next,
                                read(w.from(), "关闭"),
                                not(read(id, "异常"))));
        if (i > 0) conditions.add(read(key("part/" + w.id() + "/" + w.tracks().get(i - 1)), "曾出清"));
        result("正常释放", join(Op.AND, conditions));
    }

    private void signal(Device d) {
        if (plan.external.contains(id)) {
            result("邻端表示", read(id, "开放"));
            return;
        }
        if (type == Op.RESULT && member.equals(LinePorts.DIR_FEEDBACK)) {
            var profile = project.station.profile(id);
            Node expr;
            if (profile.use() == StationDesign.Use.IN) expr = add(Op.TRUE, "", "");
            else if (profile.use() == StationDesign.Use.OUT && !profile.reverse())
                expr = add(Op.FALSE, "", "");
            else if (profile.use() == StationDesign.Use.OUT
                    || profile.use() == StationDesign.Use.BOTH)
                expr = read(id, "开放");
            else expr = add(Op.FALSE, "", "");
            result(LinePorts.DIR_FEEDBACK, expr);
            return;
        }
        var lamps = project.lamps(id);
        var red = lamps.stream().filter(s -> s.startsWith("H")).findFirst().orElse("灭");
        var yellow = lamps.stream().filter(s -> s.startsWith("U")).toList();
        var green = lamps.stream().filter(s -> s.startsWith("L")).findFirst().orElse(null);
        lamp(red, read(d.area(), "全站封锁"));
        if (plan.signals.get(id).kind() == SurveyRails.SignalKind.BLOCK) {
            for (var w : plan.ways.values())
                if (w.block() && w.from().equals(id)) {
                    var clear = read(w.id(), "空闲");
                    var next = read(w.to(), "开放");
                    if (green != null && !yellow.isEmpty())
                        lamp(
                                green + "+" + yellow.getFirst(),
                                all(clear, next, read(w.to(), "显示 U")));
                    if (green != null) lamp(green, all(clear, next));
                    if (!yellow.isEmpty()) lamp(yellow.getFirst(), all(clear, read(w.to(), "关闭")));
                }
        } else {
            String side = key("direction/" + id + "/true"),
                    straight = key("direction/" + id + "/false");
            String large = key("frog/" + id + "/true");
            if (plan.signals.get(id).kind() == SurveyRails.SignalKind.ENTRY
                    && project.objects.containsKey(large)
                    && yellow.size() >= 2) {
                var direct = add(Op.READ, large, "开放");
                direct.also.addAll(List.of("次架开放", "接续全部直向"));
                var diverge = add(Op.READ, large, "开放");
                diverge.also.addAll(List.of("次架开放", "接续侧向均≥18号"));
                lamp(yellow.getFirst() + "S+" + yellow.get(1), add(Op.OR, "", "", direct, diverge));
            }
            if (project.objects.containsKey(side) && !yellow.isEmpty())
                lamp(String.join("+", yellow.stream().limit(2).toList()), read(side, "开放"));
            if (project.objects.containsKey(straight)) {
                if (green != null && plan.signals.get(id).kind() != SurveyRails.SignalKind.ENTRY)
                    lamp(green, all(read(straight, "开放"), read(d.area(), "允许发车")));
                if (!yellow.isEmpty()) lamp(yellow.getFirst(), read(straight, "开放"));
            }
        }
        lamp(red, add(Op.TRUE, "", ""));
        output = add(type, id, member);
        for (int i = 0; i < lampInputs.size(); i++)
            output.rule("", lampCodes.get(i), lampInputs.get(i).id);
    }

    static final List<String> CODES = List.of("HB", "HU", "UU", "UUS", "U2", "U2S", "U", "LU", "L");

    /** Both carriers use the same route and feedback checks. Keep these as editable attributes. */
    private Node codeRequest(Way w, String code, String track) {
        if (code.equals("U2") || code.equals("U2S")) {
            // Only an unambiguous following block can preannounce the next turnout.
            if (!w.block()) return add(Op.FALSE, "", "");
            var next = plan.next(w.id(), true).stream().map(plan.ways::get).filter(Way::block).toList();
            if (next.size() != 1) return add(Op.FALSE, "", "");
            return all(read(w.to(), "开放"), read(next.getFirst().to(),
                    code.equals("U2S") ? "显示 UUS" : "显示 UU"));
        }
        var lamp = read(w.to(), "显示 " + (code.equals("HU") ? "H" : code));
        return w.block() ? lamp : all(read(key("part/" + w.id() + "/" + track), "持有"), lamp);
    }

    private String chainBoundaryGate(
            Way start,
            boolean forward,
            Map<String, List<Way>> arriving,
            Map<String, List<Way>> leaving) {
        var cur = start;
        var visited = new HashSet<String>();
        while (visited.add(cur.id())) {
            String sigId = forward ? cur.to() : cur.from();
            var sig = plan.signals.get(sigId);
            if (sig == null) return null;
            if (sig.entry()) return sig.terminal() != null ? sigId : null;
            var in = arriving.getOrDefault(sigId, List.of());
            var out = leaving.getOrDefault(sigId, List.of());
            if (in.size() != 1 || out.size() != 1) return null;
            cur = forward ? out.getFirst() : in.getFirst();
        }
        return null;
    }

    private void codes() {
        boolean section = project.objects.get(id).kind() == Kind.SIGNAL_SECTION;
        var tracks = section ? project.codeRecipients(id) : List.of(id);
        var areas = tracks.stream().map(t -> project.objects.get(t).area()).distinct().toList();
        if (type == Op.CODE) {
            var inputs = new ArrayList<Node>();
            var blocks = plan.ways.values().stream().filter(Way::block)
                    .filter(w -> !Collections.disjoint(w.tracks(), tracks)).toList();
            var arriving = new HashMap<String, List<Way>>();
            var leaving = new HashMap<String, List<Way>>();
            for (var w : plan.ways.values()) {
                if (!w.block()) continue;
                arriving.computeIfAbsent(w.to(), k -> new ArrayList<>()).add(w);
                leaving.computeIfAbsent(w.from(), k -> new ArrayList<>()).add(w);
            }
            boolean measured = !blocks.isEmpty()
                    && blocks.stream().noneMatch(w -> project.station.blockBand(w).isEmpty());
            // A single measured carrier and running direction still uses the editable per-code attributes.
            // Separate opposing block requests whenever they share the same track or carrier band.
            boolean sameRunDir = blocks.size() == 1
                    || (blocks.stream().map(project.station::blockDirection).distinct().count() == 1
                            && !project.station.blockDirection(blocks.getFirst()).isEmpty());
            boolean oneBand = measured && areas.size() == 1
                    && blocks.stream().allMatch(w -> w.area().equals(areas.getFirst()))
                    && blocks.stream().map(project.station::blockBand).distinct().count() == 1
                    && sameRunDir;
            for (String direction : List.of("下行", "上行")) {
                for (String code : CODES) {
                    var requests = new ArrayList<Node>();
                    if (measured) {
                        String port = code + "码条件";
                        boolean override = project.combinations.graph(
                                new InterlockingProject.Page(id, port)) != null;
                        var seenAreas = new HashSet<String>();
                        for (var block : blocks) {
                            if (!project.station.blockBand(block).equals(direction)) continue;
                            if (oneBand) {
                                requests.add(read(id, port));
                                break;
                            }
                            String runDir = project.station.blockDirection(block);
                            boolean sharedBand = blocks.stream().anyMatch(other ->
                                    other != block
                                            && project.station.blockBand(other).equals(direction)
                                            && (runDir.isEmpty()
                                                    || !project.station
                                                            .blockDirection(other)
                                                            .equals(runDir)));
                            if (sharedBand) {
                                String destGate = chainBoundaryGate(block, true, arriving, leaving);
                                String originGate =
                                        chainBoundaryGate(block, false, arriving, leaving);
                                String areaDirKey =
                                        block.area() + "/" + runDir + "/" + originGate + "/" + destGate;
                                if (override && !seenAreas.add(areaDirKey)) continue;
                                if (runDir.isEmpty()) {
                                    requests.add(add(Op.FALSE, "", ""));
                                    continue;
                                }
                                String oppRunDir = runDir.equals("下行") ? "上行" : "下行";
                                var areaActive = all(
                                        read(block.area(), runDir),
                                        not(read(block.area(), oppRunDir)));
                                Node activeDir = areaActive;
                                if (destGate != null || originGate != null) {
                                    var d =
                                            destGate != null
                                                    ? read(destGate, LinePorts.DIR_FEEDBACK)
                                                    : add(Op.FALSE, "", "");
                                    var o =
                                            originGate != null
                                                    ? read(originGate, LinePorts.DIR_FEEDBACK)
                                                    : add(Op.FALSE, "", "");
                                    activeDir =
                                            add(
                                                    Op.OR,
                                                    "",
                                                    "",
                                                    all(d, not(o)),
                                                    all(not(d), not(o), areaActive));
                                }
                                requests.add(all(
                                        override ? read(id, port) : codeRequest(block, code, id),
                                        activeDir));
                                continue;
                            }
                            if (override) {
                                if (seenAreas.add(block.area()))
                                    requests.add(
                                            all(read(id, port), read(block.area(), direction)));
                                continue;
                            }
                            requests.add(codeRequest(block, code, id));
                        }
                        inputs.add(join(Op.OR, requests));
                        continue;
                    }
                    if (areas.size() == 1)
                        requests.add(
                                all(read(id, code + "码条件"), read(areas.getFirst(), direction)));
                    for (var track : tracks) {
                        var area = project.objects.get(track).area();
                        // Across a jurisdiction boundary the requesting direction must come from
                        // the same area.
                        if (areas.size() > 1)
                            requests.add(all(read(track, code + "码条件"), read(area, direction)));
                        for (var way : plan.ways.values())
                            if (!way.area().equals(area)
                                    && way.tracks().contains(track)
                                    && (way.block() || project.enabledRoutes.contains(way.id())))
                                requests.add(
                                        all(
                                                codeRequest(way, code, track),
                                                read(way.area(), direction)));
                    }
                    inputs.add(join(Op.OR, requests));
                }
            }
            output = add(type, id, member);
            for (int i = 0; i < inputs.size(); i++)
                output.rule(
                        i < CODES.size() ? "下行" : "上行",
                        CODES.get(i % CODES.size()),
                        inputs.get(i).id);
            return;
        }
        var requests = new ArrayList<Node>();
        if (section) {
            for (var track : tracks) requests.add(read(track, member));
        } else {
            String code = member.substring(0, member.length() - "码条件".length());
            for (var w : plan.ways.values())
                if (w.area().equals(project.objects.get(id).area())
                        && w.tracks().contains(id)
                        && (w.block() || project.enabledRoutes.contains(w.id())))
                    requests.add(codeRequest(w, code, id));
        }
        result(member, join(Op.OR, requests));
    }
}
