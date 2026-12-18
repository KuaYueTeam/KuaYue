package cn.kycraft.kuayue.interlocking.design;

import static cn.kycraft.kuayue.interlocking.design.CombinationTemplate.*;
import static cn.kycraft.kuayue.interlocking.design.InterlockingProject.*;
import static cn.kycraft.kuayue.interlocking.design.LogicGraph.*;

import cn.kycraft.kuayue.interlocking.survey.InterlockingPlan.Kind;
import cn.kycraft.kuayue.interlocking.survey.InterlockingPlan.Way;
import cn.kycraft.kuayue.interlocking.survey.SurveyRails.SignalKind;
import cn.kycraft.kuayue.interlocking.survey.Td5Layout;

import java.util.*;

/**
 * Installation step for the supplied 6502 library. Emits ordinary editable pages on a fresh design
 * copy. No runtime route matching, renderer overrides or frame numbers.
 */
public final class StationWiring6502 {
    private final InterlockingProject p;
    private final Td5Layout board;
    private final Map<String, String> shuntAux = new HashMap<>(), qByTrack = new HashMap<>();
    private final Map<String, String> main = new LinkedHashMap<>(), drives = new LinkedHashMap<>();
    private final Map<String, List<String>> ends = new HashMap<>();
    private final Map<String, Terminal> feeds = new HashMap<>();
    private final Map<String, String> forkAt = new HashMap<>(), exchanged = new HashMap<>();
    private final Map<String, Map<String, List<Object>>> extras = new LinkedHashMap<>();
    private final Map<String, List<Object>> denied = new LinkedHashMap<>();
    private final Map<String, Map<String, List<String>>> keys = new LinkedHashMap<>();

    private record Terminal(String owner, String pin) {}

    private record Contact(String owner, String member) {}

    private record Group(Op op, List<Object> parts) {}

    private static Contact read(String owner, String member) {
        return new Contact(Objects.requireNonNull(owner, member), member);
    }

    private static Group any(Object... parts) {
        return new Group(Op.OR, List.of(parts));
    }

    private static Group all(Object... parts) {
        return new Group(Op.AND, List.of(parts));
    }

    private static Group not(Object part) {
        return new Group(Op.NOT, List.of(part));
    }

    private static Node draw(LogicGraph g, Object expr, int[] y) {
        if (expr instanceof Boolean b)
            return g.add(b ? Op.TRUE : Op.FALSE, "", "", 10, y[0] += 100);
        if (expr instanceof Contact c) {
            y[0] += 100;
            return g.add(Op.READ, c.owner, c.member, 10, y[0]);
        }
        var gate = (Group) expr;
        var args = gate.parts.stream().map(part -> draw(g, part, y)).toList();
        if (args.size() == 1 && gate.op != Op.NOT) return args.getFirst();
        int x = 200 + args.stream().mapToInt(a -> a.x).max().orElseThrow();
        var n = g.add(gate.op, "", "", x, (args.getFirst().y + args.getLast().y) / 2);
        for (int i = 0; i < args.size(); i++) {
            if (i >= n.sources.size()) n.addInput();
            g.wire(args.get(i).id, n, i);
        }
        return n;
    }

    private static LogicGraph result(String id, String key, Object expr) {
        var g = new LogicGraph();
        var leaf = draw(g, expr, new int[] {-70});
        g.wire(leaf.id, g.add(Op.RESULT, id, key, leaf.x + 200, leaf.y), 0);
        return g;
    }

    private void wire(String owner, String key, Object expr) {
        var page = new Page(owner, key);
        if (p.edits.graphs.putIfAbsent(page.id(), result(owner, key, expr)) != null)
            throw new IllegalArgumentException("已有接线 " + p.name(owner) + " " + key);
    }

    private StationWiring6502(InterlockingProject project, Td5Layout board) {
        this.p = project;
        this.board = board;
    }

    public record Indication(
            String signal, String outlet, String title, boolean indicated, List<Way> paths) {}

    public static void connect(
            InterlockingProject project,
            Td5Layout board,
            List<Indication> indications,
            Set<String> insideShunts) {
        var installer = new StationWiring6502(project, board);
        installer.index();
        for (var indication : indications) installer.direction(indication);
        installer.install(insideShunts);
    }

    // Expose the separate indicator as an editable Attribute. A route selected
    // on the desk alone must never light it, nor may a shunting aspect do so.
    static String directionId(String outlet) {
        return "route_" + outlet.substring(0, 8);
    }

    private void direction(Indication indication) {
        var s = indication.signal;
        List<Object> tests = new ArrayList<>();
        tests.add(read(main.get(s), "@LXJ"));
        tests.add(read(s, "开放"));
        for (String lamp : p.lamps(s)) if (lamp.startsWith("B")) tests.add(not(read(s, lamp)));
        var options = new ArrayList<Object>();
        for (var way : indication.paths) {
            var proof = new ArrayList<Object>();
            for (var e : way.points().entrySet()) {
                boolean normal = p.normal(e.getKey()).equals(e.getValue());
                proof.add(read(e.getKey(), normal ? "定位表示" : "反位表示"));
                proof.add(not(read(e.getKey(), "失表示")));
            }
            if (!proof.isEmpty()) options.add(all(proof.toArray()));
        }
        if (!options.isEmpty() && options.size() == indication.paths.size())
            tests.add(any(options.toArray()));
        String id =
                indication.indicated
                        ? directionId(indication.outlet)
                        : "departure_" + indication.outlet.substring(0, 8);
        var page = p.create(s, id, indication.title, false);
        var outlets = indication.indicated ? p.edits.directionOutlets : p.edits.departureOutlets;
        outlets.put(page.id(), indication.outlet);
        wire(s, page.member(), all(tests.toArray()));
    }

    private String child(String owner, String role) {
        var i = p.edits.instances.get(owner);
        var t = p.edits.templates.get(i.template());
        var key =
                t.roles.entrySet().stream()
                        .filter(r -> r.getValue().id().equals(role))
                        .findFirst()
                        .orElseThrow()
                        .getKey();
        return i.children().get(key).target();
    }

    private void index() {
        // Read the end of each measured span at a mapped fork terminal. Both sides of
        // the insulating joint keep their own terminal; crossing geometry never joins legs.
        for (var entry : p.edits.instances.entrySet()) {
            String owner = entry.getKey();
            var t = p.edits.templates.get(entry.getValue().template());
            switch (t.id) {
                case "DXF" -> shuntAux.put(child(child(owner, "DX"), "host"), owner);
                case "Q" -> qByTrack.put(child(owner, "host"), owner);
                case "LXZ", "DX" -> main.put(child(owner, "host"), owner);
                case "DD", "SDF" -> drives.put(child(owner, "host"), owner);
                case "1LXF", "2LXF" ->
                        ends.computeIfAbsent(child(owner, "stock"), k -> new ArrayList<>())
                                .add(owner);
            }
            var mount = p.bus.mount(owner);
            if (mount == null || !mount.leg.isEmpty() || mount.mapping.size() != 3) continue;
            forkAt.put(mount.host, owner);
            if (t.id.equals("SDZ1") || t.id.equals("SDZ2")) {
                var physical = child(child(owner, "drive"), "host");
                if (!mount.host.equals(physical)) exchanged.put(owner, physical);
            }
            for (var pair : mount.mapping.entrySet()) {
                String span = p.bus.topology.legs(mount.site).get(pair.getValue()).span();
                feeds.putIfAbsent(span, new Terminal(owner, pair.getKey()));
                for (int line : new int[] {14, 15}) {
                    var terminal = line(owner, pair.getKey(), line);
                    if (p.definition(new Page(owner, terminal.member)) == null)
                        throw new IllegalArgumentException(
                                p.name(owner) + " 缺少 " + terminal.member);
                }
            }
        }
        // A surveyed bend may split a conductor into several spans. Continue
        // through degree-two joins only, never through a turnout or an insulator.
        var queue = new ArrayDeque<>(feeds.keySet());
        while (!queue.isEmpty()) {
            var here = queue.removeFirst();
            var ends = p.plan.ends.get(here);
            for (var site : List.of(ends.a(), ends.b())) {
                var legs = p.bus.topology.legs(site);
                if (legs.size() != 2) continue;
                for (var next : legs.values()) {
                    if (!p.plan.spans
                            .get(here)
                            .track()
                            .equals(p.plan.spans.get(next.span()).track())) continue;
                    if (feeds.putIfAbsent(next.span(), feeds.get(here)) == null)
                        queue.addLast(next.span());
                }
            }
        }
    }

    private void stock(Td5Layout.Strip strip, Td5Layout.Element el, List<String> aux) {
        if (aux.size() != 2) throw new IllegalArgumentException("股道未配齐两端 " + el.name());
        var end = aux.getFirst();
        if (!child(end, "opposite").equals(aux.getLast())
                || !child(aux.getLast(), "opposite").equals(end))
            throw new IllegalArgumentException("股道两端未相互照查 " + el.name());
        wire(strip.element(), "白光", read(end, "@2B"));
        wire(strip.element(), "红光", read(end, board.isStockMiddle(strip) ? "@3H" : "@1H"));
    }

    private Contact line(String owner, String pin, int number) {
        return read(owner, (number == 14 ? "@white" : "@red") + pin);
    }

    // Figs. 7-21 and 7-22. The SDZs are interchanged to keep Q in the path.
    // B now indicates the outside arm, C belongs to the opposite fork.
    // The shared straight window is fed only with both normal proofs.
    private Object lamp(Terminal t, int number) {
        var target = exchanged.get(t.owner);
        if (target == null) return line(t.owner, t.pin, number);
        var other = forkAt.get(target);
        if (!p.bus.mount(t.owner).host.equals(exchanged.get(other)))
            throw new IllegalArgumentException("换位组合缺少对端 " + p.name(t.owner));
        return switch (t.pin) {
            case "A" -> all(line(t.owner, "B", number), line(other, "B", number));
            case "B" -> line(t.owner, "B", number);
            case "C" -> line(other, "C", number);
            default -> throw new IllegalArgumentException(t.pin);
        };
    }

    private void strips() {
        var done = new HashSet<String>();
        for (var strip : board.strips()) {
            String id = strip.element();
            if (strip.track().isEmpty() || !done.add(id)) continue;
            var el = board.elements().get(id);
            var aux = ends.get(strip.track());
            if (aux != null) {
                stock(strip, el, aux);
                continue;
            }
            var source = feeds.get(el.source());
            if (source == null) {
                var q = qByTrack.get(strip.track());
                if (q == null)
                    throw new IllegalArgumentException(
                            "缺光带取电点 " + el.name() + " · " + p.name(strip.track()));
                wire(id, "白光", read(q, "@white"));
                wire(id, "红光", read(q, "@red"));
                continue;
            }
            wire(id, "白光", lamp(source, 14));
            wire(id, "红光", lamp(source, 15));
        }
    }

    private void key(String owner, String input, String button) {
        keys.computeIfAbsent(owner, k -> new HashMap<>())
                .computeIfAbsent(input, k -> new ArrayList<>())
                .add(button);
    }

    private boolean has(String source, String code) {
        return source != null
                && board.elements().containsKey(Td5Layout.elementId(board.area(), source, code));
    }

    private String element(String source, String code) {
        if (!has(source, code))
            throw new IllegalArgumentException(p.name(source) + " 缺少控制盘元件 " + code + "，请核对盘面");
        return Td5Layout.elementId(board.area(), source, code);
    }

    // The lamp takes two ticks to reach the 30% proof threshold. A transient absence
    // during transfer must not be reported as a broken filament. The delay applies
    // only to the panel warning, never to the proving contacts used by the signal.
    private Group lossAfterTransfer(String signal, String id, String name, Object condition) {
        return all(condition, delayedPickup(signal, id, name, condition, 4));
    }

    private Contact delayedPickup(
            String signal, String id, String name, Object condition, int ticks) {
        var page = p.create(signal, id, name, true);
        var graph = new LogicGraph();
        var root = draw(graph, condition, new int[] {-70});
        var inverse = graph.add(Op.NOT, "", "", root.x + 180, root.y + 120);
        graph.wire(root.id, inverse, 0);
        var out = graph.add(Op.STATE, signal, page.member(), root.x + 380, root.y);
        out.setDelayTicks = ticks;
        graph.wire(root.id, out, 0);
        graph.wire(inverse.id, out, 1);
        p.edits.graphs.put(page.id(), graph);
        return read(signal, page.member());
    }

    private void alarm(String side, String f) {
        if (!has(board.area(), side + "DSD")) return;
        String dsd = element(board.area(), side + "DSD"), dsa = element(board.area(), side + "DSA");
        var contacts =
                main.entrySet().stream()
                        .filter(e -> child(e.getValue(), "F").equals(f))
                        .map(e -> read(e.getKey(), "主灯丝断丝"))
                        .toArray();
        if (contacts.length == 0) return;
        // XDSJ/SDSJ are slow-pickup relays (3 s). No alarm on a brief transfer.
        var fault = delayedPickup(dsd, "DSJ", "主灯丝断丝继电器", any(contacts), 3 * 20);
        wire(dsd, "点亮", fault);
        wire(dsd, "闪光", fault);
        // DSA cuts the sound only. With DSA retained the bell rings again on repair.
        wire(dsa, "鸣铃", new Group(Op.XOR, List.of(fault, read(dsa, "按下"))));
    }

    private Contact lens(String signal, String colour) {
        return read(
                signal,
                p.lamps(signal).stream()
                        .filter(id -> id.startsWith(colour))
                        .findFirst()
                        .orElseThrow());
    }

    // The desk repeats the main signal. An outdoor route indicator has its own
    // feedback, even when both it and the shunting aspect use white light.
    private void repeaters(String signal, SignalKind kind, String head, String auxiliary) {
        var open = read(signal, "开放");
        var dark = not(read(signal, "有效"));
        if (kind == SignalKind.ENTRY) {
            var guide = read(auxiliary, "@YXJ");
            var red = lens(signal, "H");
            var white = lens(signal, "B");
            var proceed = all(open, not(white));
            wire(element(signal, "绿"), "点亮", proceed);
            wire(element(signal, "红"), "点亮", not(proceed));
            wire(
                    element(signal, "红"),
                    "闪光",
                    lossAfterTransfer(
                            signal, "stopLoss", "红灯灭灯", all(not(red), not(read(head, "@LXJ")))));
            wire(element(signal, "白"), "点亮", any(guide, all(red, white)));
            wire(
                    element(signal, "白"),
                    "闪光",
                    lossAfterTransfer(signal, "guideLoss", "引导白灯灭灯", all(guide, not(white))));
        } else if (kind == SignalKind.SHUNT) {
            var stopLost =
                    lossAfterTransfer(
                            signal, "stopLoss", "蓝灯灭灯", all(dark, not(read(head, "@DXJ"))));
            wire(element(signal, "白"), "点亮", any(all(open, lens(signal, "B")), stopLost));
            wire(element(signal, "白"), "闪光", stopLost);
        } else if (has(signal, "白")) {
            var white = lens(signal, "B");
            var stopLost =
                    lossAfterTransfer(
                            signal,
                            "stopLoss",
                            "红灯灭灯",
                            all(dark, not(read(head, "@LXJ")), not(read(head, "@DXJ"))));
            wire(element(signal, "绿"), "点亮", all(open, not(white)));
            wire(element(signal, "白"), "点亮", any(all(open, white), stopLost));
            wire(element(signal, "白"), "闪光", stopLost);
        } else {
            wire(element(signal, "绿"), "点亮", open);
        }
    }

    // AJ records a selection (flashing); FKJ holds only the starting button
    // until that signal opens. LA and DA never share the same indication.
    private void routeButton(
            String signal, String code, String controller, Object selected, Object held) {
        var id = element(signal, code);
        key(controller, "#" + code, id);
        wire(id, "点亮", any(selected, held));
        wire(id, "闪光", selected);
    }

    // A call to an unbuilt movement must not enter the selection circuit. Position
    // and lock proofs are also wired into the terminal, independently of the desk.
    private void bind(String unit, String pin, Object expression) {
        extras.computeIfAbsent(unit, k -> new LinkedHashMap<>())
                .computeIfAbsent(pin, k -> new ArrayList<>())
                .add(expression);
    }

    private Object aligned(Way route) {
        var proofs = new ArrayList<Object>();
        for (var e : route.points().entrySet()) {
            boolean normal = p.normal(e.getKey()).equals(e.getValue());
            proofs.add(read(e.getKey(), normal ? "定位表示" : "反位表示"));
            proofs.add(not(read(e.getKey(), "失表示")));
            proofs.add(read(e.getKey(), "反馈有效"));
        }
        return proofs.isEmpty() ? Boolean.TRUE : all(proofs.toArray());
    }

    private void routeConditions(Map<String, String> auxiliary) {
        for (var e : p.station.ends.values()) {
            var id = e.gate();
            if (p.station.profile(id).block()
                    == cn.kycraft.kuayue.interlocking.survey.StationDesign.Block.FOUR)
                bind(auxiliary.get(id), "#four", true);
        }
        for (var w : p.plan.ways.values()) {
            if (w.block()) continue;
            String start = main.get(w.from()), end = main.get(p.plan.terminal(w));
            // Surveyed arrivals end at the far exit. The receiving button and
            // the terminal of the selection network sit at the near end of the stock.
            if (start != null
                    && end != null
                    && p.plan.terminal(w).equals(w.to())
                    && p.plan.signals.get(w.to()).kind() == SignalKind.EXIT
                    && !child(start, "F").equals(child(end, "F"))) {
                end = main.get(child(child(auxiliary.get(w.to()), "opposite"), "host"));
            }
            if (start == null || end == null) continue;
            var requested = any(read(start, "@start"), read(start, "@FKJ"), read(start, "@KJ"));
            if (!p.enabledRoutes.contains(w.id())) {
                boolean other =
                        p.plan.ways.values().stream()
                                .anyMatch(
                                        b ->
                                                b.from().equals(w.from())
                                                        && b.to().equals(w.to())
                                                        && p.enabledRoutes.contains(b.id()));
                if (!other)
                    denied.computeIfAbsent(end, k -> new ArrayList<>())
                            .add(all(read(start, "@button"), read(end, "@asEnd")));
                bind(end, "#blocked", other ? all(requested, aligned(w)) : requested);
                continue;
            }
            var r = p.edits.station.routes.get(w.id());
            var checks = new ArrayList<Object>();
            if (!r.guards().isEmpty() || !r.followers().isEmpty()) {
                var path = all(requested, aligned(w));
                var guards = new LinkedHashMap<>(r.guards());
                for (var g : r.guards().entrySet()) {
                    var peer = p.edits.paired.get(g.getKey());
                    if (peer != null) guards.putIfAbsent(peer, g.getValue());
                }
                for (var g : guards.entrySet()) {
                    var id = g.getKey();
                    if (!drives.containsKey(id))
                        throw new IllegalArgumentException(
                                p.name(w.id()) + " 缺少防护道岔 " + p.name(id));
                    if (w.points().containsKey(id)) {
                        if (g.getValue() == p.normal(id).equals(w.points().get(id)))
                            throw new IllegalArgumentException(
                                    p.name(w.id()) + " 防护与经由要求相反 " + p.name(id));
                        continue;
                    }
                    var unit = drives.get(id);
                    var correct = read(unit, g.getValue() ? "@FBJ" : "@DBJ");
                    bind(unit, g.getValue() ? "#protectR" : "#protectD", path);
                    bind(unit, "#protectLock", all(path, correct));
                    checks.add(not(all(correct, read(id, "锁闭表示"))));
                }
                for (var g : r.followers().entrySet()) {
                    var unit = drives.get(g.getKey());
                    if (unit == null)
                        throw new IllegalArgumentException(p.name(w.id()) + " 缺少带动道岔");
                    bind(unit, g.getValue() ? "#protectR" : "#protectD", path);
                }
            }
            for (var other : p.enabledRoutes) {
                if (!p.edits.enemies.contains(InterlockingProject.pair(w.id(), other))) continue;
                var b = p.plan.ways.get(other);
                if (!b.from().equals(w.from()))
                    checks.add(all(read(main.get(b.from()), "@held"), aligned(b)));
            }
            if (!checks.isEmpty())
                bind(end, "#blocked", all(requested, aligned(w), any(checks.toArray())));
        }
    }

    private void install(Set<String> insideShunts) {
        strips();
        var throats = new HashMap<String, String>();
        var auxiliary = new HashMap<String, String>();
        p.edits.instances.forEach(
                (id, i) -> {
                    var type = p.edits.templates.get(i.template()).id;
                    if (type.equals("F")) throats.put(p.name(id), id);
                    if (type.equals("YX") || type.equals("1LXF") || type.equals("2LXF"))
                        auxiliary.put(child(id, "host"), id);
                });
        for (var signal : main.keySet()) {
            var head = main.get(signal);
            var gate = p.plan.signals.get(signal);
            var aux = auxiliary.get(signal);
            var start = read(head, "@FKJ");
            if (gate.kind() == SignalKind.SHUNT) {
                routeButton(
                        signal,
                        "DA",
                        shuntAux.getOrDefault(signal, head),
                        read(head, "@button"),
                        start);
            } else {
                var train = read(head, "@LKJ");
                // LKJ takes over the start indication one cycle before FKJ picks up.
                var held = all(train, any(read(head, "@JXJ"), start));
                routeButton(signal, "LA", head, read(aux, "@LAJ"), held);
                if (gate.kind() == SignalKind.ENTRY) {
                    key(aux, "#guide", element(signal, "YA"));
                    wire(element(signal, "YA"), "点亮", read(aux, "@YAJ"));
                } else if (has(signal, "DA"))
                    routeButton(signal, "DA", head, read(aux, "@DAJ"), all(start, not(train)));
            }
            repeaters(signal, gate.kind(), head, aux);
        }
        for (var source : drives.keySet()) {
            var drive = drives.get(source);
            if (!has(source, "CA")) {
                if (has(p.edits.paired.get(source), "CA")) continue;
                throw new IllegalArgumentException(p.name(source) + " 缺少道岔按钮");
            }
            key(drive, "#CA", element(source, "CA"));
            wire(element(source, "dir0"), "点亮", read(drive, "@showD"));
            wire(element(source, "dir1"), "点亮", read(drive, "@showR"));
        }
        for (var entry : throats.entrySet()) {
            var side = entry.getKey() + " ";
            var f = entry.getValue();
            for (String key : List.of("TGA", "TCA", "YZSA", "ZQA", "ZRA", "ZDA", "ZFA")) {
                if (has(board.area(), side + key))
                    key(
                            Set.of("TGA", "TCA", "YZSA").contains(key) ? child(f, "power") : f,
                            "#" + key,
                            element(board.area(), side + key));
            }
            alarm(side, f);
            for (String k : List.of("ZDA", "ZFA", "ZQA", "ZRA"))
                if (has(board.area(), side + k)) {
                    String button = element(board.area(), side + k);
                    Object source =
                            switch (k) {
                                case "ZDA" -> read(f, "@ZDJ");
                                case "ZFA" -> read(f, "@ZFJ");
                                case "ZRA" -> read(f, "@ZRJ");
                                default -> all(read(f, "@ZQJ"), read(button, "按下"));
                            };
                    wire(button, "点亮", source);
                }
            if (has(board.area(), side + "YZSA"))
                wire(element(board.area(), side + "YZSA"), "点亮", read(f, "@YZSJ"));
            if (has(board.area(), side + "进路排列"))
                wire(element(board.area(), side + "进路排列"), "点亮", read(f, "@direction"));
        }
        for (var dx : insideShunts) keys.computeIfAbsent(dx, k -> new LinkedHashMap<>());
        routeConditions(auxiliary);
        for (var unit : extras.keySet()) keys.computeIfAbsent(unit, k -> new LinkedHashMap<>());
        var bindings = bindingPages(p, "TD5", "控制盘按钮与进路条件", keys.keySet());
        keys.forEach(
                (target, inputs) -> {
                    var page = bindings.get(target);
                    var g = p.graph(page);
                    var out = g.output();
                    if (insideShunts.contains(target))
                        g.wire(
                                g.add(Op.TRUE, "", "", 10, 0).id,
                                out,
                                out.bindings.indexOf("#inside"));
                    int[] y = {insideShunts.contains(target) ? 30 : -70};
                    inputs.forEach(
                            (pin, buttons) -> {
                                int slot = out.bindings.indexOf(pin);
                                if (slot < 0)
                                    throw new IllegalStateException(
                                            "未声明输入 " + p.name(target) + " " + pin);
                                Object expr =
                                        any(buttons.stream().map(b -> read(b, "按下")).toArray());
                                if (denied.containsKey(target)
                                        && (pin.equals("#LA") || pin.equals("#DA")))
                                    expr = all(expr, not(any(denied.get(target).toArray())));
                                var root = draw(g, expr, y);
                                out.x = Math.max(out.x, root.x + 220);
                                g.wire(root.id, out, slot);
                            });
                    extras.getOrDefault(target, Map.of())
                            .forEach(
                                    (pin, items) -> {
                                        int slot = out.bindings.indexOf(pin);
                                        if (slot < 0)
                                            throw new IllegalArgumentException(
                                                    p.name(target) + " 未声明 " + pin);
                                        var root = draw(g, any(items.toArray()), y);
                                        out.x = Math.max(out.x, root.x + 220);
                                        g.wire(root.id, out, slot);
                                    });
                    p.edits.graphs.put(page.id(), g);
                });
    }

    // Inherited pages are regenerated on load. Use public input bindings, never
    // patch READ nodes inside a materialised instance.
    static Map<String, Page> bindingPages(
            InterlockingProject p, String id, String name, Set<String> targets) {
        var t = new CombinationTemplate();
        t.id = id;
        t.name = name;
        var links = new LinkedHashMap<String, Link>();
        var roles = new LinkedHashMap<String, String>();
        for (var target : targets) {
            String template = p.edits.instances.get(target).template();
            String role =
                    t.addRole(
                            new Role(
                                    "unit" + links.size(),
                                    p.name(target),
                                    Kind.COMBINATION,
                                    template,
                                    0,
                                    0));
            roles.put(target, role);
            links.put(role, new Link(target, true));
        }
        var lib = new LinkedHashMap<>(p.edits.templates);
        lib.put(t.uuid, t);
        var owner =
                p.combinations.instantiate(CombinationTemplate.collect(t.uuid, lib), name, links);
        var pages = new LinkedHashMap<String, Page>();
        roles.forEach((target, role) -> pages.put(target, new Page(owner, binding(role))));
        return pages;
    }
}
