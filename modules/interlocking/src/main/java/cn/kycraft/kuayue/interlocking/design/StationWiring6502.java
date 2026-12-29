package cn.kycraft.kuayue.interlocking.design;

import static cn.kycraft.kuayue.interlocking.design.InterlockingProject.*;
import static cn.kycraft.kuayue.interlocking.design.LogicGraph.*;

import cn.kycraft.kuayue.interlocking.plan.InterlockingPlan.Kind;
import cn.kycraft.kuayue.interlocking.plan.InterlockingPlan.Way;
import cn.kycraft.kuayue.interlocking.plan.SwitchZones.SwitchZone;
import cn.kycraft.kuayue.interlocking.survey.SurveyRails.SignalKind;
import cn.kycraft.kuayue.interlocking.plan.Td5Layout;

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
    private final Map<String, Map<String, List<Object>>> contacts = new LinkedHashMap<>();
    private final Map<String, List<Object>> denied = new LinkedHashMap<>();
    private final Map<String, Map<String, List<String>>> keys = new LinkedHashMap<>();

    private record Terminal(String owner, String pin) {}

    private record Contact(String owner, String member) {}

    private record Group(Op op, List<Object> parts) {}

    private static Contact read(String owner, String member) {
        return new Contact(Objects.requireNonNull(owner, member), member);
    }

    // 故障红光带可锁闭进路，不能充当列车到达或进入区间的证明。
    private static Group trainDetected(String track) {
        return all(read(track, "接收有效"), read(track, "占用"));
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
        SharedReads.combine(g);
        return g;
    }

    private void wire(String owner, String key, Object expr) {
        var page = new Page(owner, key);
        if (p.edits.graphs.putIfAbsent(page.id(), result(owner, key, expr)) != null)
            throw new IllegalArgumentException("已有接线 " + p.name(owner) + " " + key);
    }

    private final Map<String, Contact> routeStates = new HashMap<>();
    private final Map<String, SwitchZone> zoneByF;
    private final Map<String, Boolean> stockLeftByF;
    private final Map<String, String> stockByExit;
    private final Map<String, String> shuntLights;

    private StationWiring6502(
            InterlockingProject project,
            Td5Layout board,
            Map<String, SwitchZone> zoneByF,
            Map<String, Boolean> stockLeftByF,
            Map<String, String> stockByExit,
            Map<String, String> shuntLights) {
        this.p = project;
        this.board = board;
        this.zoneByF = zoneByF;
        this.stockLeftByF = stockLeftByF;
        this.stockByExit = stockByExit;
        this.shuntLights = shuntLights;
    }

    public record Indication(
            String signal, String outlet, String title, boolean indicated, List<Way> paths) {}

    public record BlockUnit(
            Td5Layout.BlockKind kind, String primary, String secondary, String b3, String axle) {}

    record ButtonPair(String zone, String first, String second) {}

    /** Wire a board using the same surveyed clearance checks used to place its line 8 contacts. */
    public static void connect(
            InterlockingProject project,
            Td5Layout board,
            Map<String, SwitchZone> zoneByF,
            Map<String, Boolean> stockLeftByF,
            Map<String, String> stockByExit,
            List<Indication> indications,
            Set<String> insideShunts,
            Map<String, String> shuntLights,
            Map<String, BlockUnit> blockUnits,
            Map<String, Way> mainRoutes,
            List<ButtonPair> buttonPairs,
            StationClearance clearance) {
        var installer =
                new StationWiring6502(
                        project, board, zoneByF, stockLeftByF, stockByExit, shuntLights);
        installer.index();
        for (var pair : buttonPairs)
            installer.connect(pair.zone(), "#clash", all(read(pair.first(), "@key"), read(pair.second(), "@key")));
        installer.signalContacts(mainRoutes, indications);
        installer.clearanceContacts(clearance);
        for (var indication : indications) installer.direction(indication);
        installer.install(insideShunts, blockUnits);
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
                var drive = drives.get(e.getKey());
                proof.add(
                        drive != null
                                ? read(drive, normal ? "@DBJ" : "@FBJ")
                                : read(e.getKey(), normal ? "定位表示" : "反位表示"));
            }
            if (!proof.isEmpty()) options.add(all(proof.toArray()));
        }
        if (!options.isEmpty() && options.size() == indication.paths.size())
            tests.add(any(options.toArray()));
        String id =
                indication.indicated
                        ? directionId(indication.outlet)
                        : "departure_" + indication.outlet.substring(0, 8);
        var page = p.generatedField(s, id, indication.title, false);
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

    private String deviceArea(String id) {
        var d = p.plan.devices.get(id);
        return d == null ? "" : d.area();
    }

    private void index() {
        String area = board.area();
        // Read the end of each measured span at a mapped fork terminal. Both sides of
        // the insulating joint keep their own terminal; crossing geometry never joins legs.
        for (var entry : p.edits.instances.entrySet()) {
            String owner = entry.getKey();
            var t = p.edits.templates.get(entry.getValue().template());
            switch (t.id) {
                case "DXF" -> {
                    String host = child(child(owner, "DX"), "host");
                    if (area.equals(deviceArea(host))) shuntAux.put(host, owner);
                }
                case "Q" -> {
                    String host = child(owner, "host");
                    if (area.equals(deviceArea(host))) qByTrack.put(host, owner);
                }
                case "LXZ", "DX" -> {
                    String host = child(owner, "host");
                    if (area.equals(deviceArea(host))) main.put(host, owner);
                }
                case "DD", "SDF" -> {
                    String host = child(owner, "host");
                    if (area.equals(deviceArea(host))) drives.put(host, owner);
                }
                case "1LXF", "2LXF" -> {
                    String host = child(owner, "host");
                    var hostSig = p.plan.signals.get(host);
                    if (hostSig != null
                            && hostSig.kind() == SignalKind.EXIT
                            && area.equals(deviceArea(host)))
                        ends.computeIfAbsent(child(owner, "stock"), k -> new ArrayList<>())
                                .add(owner);
                }
            }
            var mount = p.bus.mount(owner);
            if (mount == null
                    || !mount.leg.isEmpty()
                    || mount.mapping.size() != 3
                    || !area.equals(deviceArea(mount.host))) continue;
            forkAt.put(mount.host, owner);
            if (t.id.equals("SDZ1") || t.id.equals("SDZ2")) {
                var physical = child(child(owner, "drive"), "host");
                if (!mount.host.equals(physical)) exchanged.put(owner, physical);
            }
            for (var pair : mount.mapping.entrySet()) {
                var leg = p.bus.topology.leg(pair.getValue());
                if (leg == null) continue;
                String span = leg.span();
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
                    if (!area.equals(p.plan.spans.get(next.span()).area())) continue;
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
        if (aux.isEmpty() || aux.size() > 2)
            throw new IllegalArgumentException("股道未配齐两端 " + el.name());
        var end = aux.getFirst();
        if (aux.size() == 2
                && (!child(end, "opposite").equals(aux.getLast())
                        || !child(aux.getLast(), "opposite").equals(end)))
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
            case "C" -> line(t.owner, "C", number);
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
        var page = p.generatedField(signal, id, name, true);
        var graph = new LogicGraph();
        var root = draw(graph, condition, new int[] {-70});
        var inverse = graph.add(Op.NOT, "", "", root.x + 180, root.y + 120);
        graph.wire(root.id, inverse, 0);
        var out = graph.add(Op.STATE, signal, page.member(), root.x + 380, root.y);
        out.setDelayTicks = ticks;
        graph.wire(root.id, out, 0);
        graph.wire(inverse.id, out, 1);
        SharedReads.combine(graph);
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
        // The relay belongs to this throat. Replacing a lens must not remove its delay.
        var fault = delayedPickup(f, "DSJ", "主灯丝断丝继电器", any(contacts), 3 * 20);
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
    private void connect(String unit, String pin, Object expression) {
        contacts.computeIfAbsent(unit, k -> new LinkedHashMap<>())
                .computeIfAbsent(pin, k -> new ArrayList<>())
                .add(expression);
    }

    // Fixed inter-combination contacts are chosen once, while the drawing is generated.
    // The runtime sees only ordinary READ/AND/OR connections and the fifteen network lines.
    private void signalContacts(Map<String, Way> mainRoutes, List<Indication> departures) {
        mainRoutes.forEach((signal, way) -> connect(main.get(signal), "#mainLine", indicated(way)));
        for (var departure : departures) {
            String start = main.get(departure.signal);
            String outlet = main.get(departure.outlet);
            Way incoming = mainRoutes.get(departure.outlet);
            for (var way : departure.paths) {
                var selected = indicated(way);
                if (incoming != null && p.plan.terminal(incoming).equals(way.from())
                        && incoming.points().equals(way.points()))
                    connect(start, "#mainExit", selected);
                connect(start, "#exitSecond", all(selected, read(outlet, "@sendSecond")));
                connect(start, "#exitThird", all(selected, read(outlet, "#third")));
                connect(start, "#exitFour", all(selected, read(outlet, "#four")));
                connect(start, "#exitBranch", all(selected, read(outlet, "#branch")));
                connect(start, "#exitSupervised", all(selected, read(outlet, "#supervised")));
            }
        }
        for (var signal : main.entrySet()) {
            String head = signal.getValue();
            boolean shunt = p.plan.signals.get(signal.getKey()).kind() == SignalKind.SHUNT;
            for (String end : shunt ? List.of("A", "B") : List.of("A")) {
                var conditions = new ArrayList<Object>();
                if (shunt) {
                    Object rear = read(head, "@rear");
                    conditions.add(any(end.equals("A") ? not(rear) : rear, read(head, "#sameTrack")));
                }
                wireContact(new Requirement(head, end, Target.SECTION), head, end, conditions, new HashSet<>());
                wireContact(new Requirement(head, end, Target.TURNOUT), head, end, conditions, new HashSet<>());
            }
        }
        for (var q : qByTrack.values())
            for (String end : List.of("A", "B"))
                wireContact(new Requirement(q, end, Target.ADJACENT), q, end, List.of(), new HashSet<>());
    }

    private Object indicated(Way way) {
        var positions = new ArrayList<Object>();
        for (var point : way.points().entrySet()) {
            boolean normal = p.normal(point.getKey()).equals(point.getValue());
            positions.add(read(drives.get(point.getKey()), normal ? "@N" : "@Rpos"));
        }
        return positions.isEmpty() ? Boolean.TRUE : all(positions.toArray());
    }

    private void conditionalContact(String owner, String pin, String source, String port, List<Object> conditions) {
        Object contact = read(source, port);
        connect(owner, pin, conditions.isEmpty() ? contact : all(all(conditions.toArray()), contact));
    }

    private enum Target { SECTION, TURNOUT, ADJACENT }

    private record Requirement(String owner, String end, Target target) {}

    // Resolve the first contact in each branch once, on the assembled type drawing.
    // A trailing turnout admits only its own leg. A Q cannot prove its own next section.
    private void wireContact(Requirement need, String from, String side,
            List<Object> conditions, Set<String> path) {
        String leg = p.bus.mount(from).mapping.get(side);
        if (leg == null) return;
        var next = p.bus.neighbors.get(new BusTopology.End(from, leg));
        if (next == null || next.owner().equals(need.owner) || !path.add(next.owner())) return;
        String unit = next.owner();
        var other = p.bus.mount(unit);
        String in = other.terminal(next.leg());
        String type = p.combinations.templateCode(unit);
        if (in == null || type.equals("LXZ")) return;

        if (type.equals("Q") && need.target != Target.TURNOUT) {
            if (need.target == Target.ADJACENT) {
                conditionalContact(need.owner, "#adjacent" + need.end, unit, "@occupied", conditions);
            } else {
                conditionalContact(need.owner, "#lockProof", unit, "@locked", conditions);
                conditionalContact(need.owner, "#releaseProof", unit, "@SJ", conditions);
                conditionalContact(need.owner, "#firstTrack", unit, "@occupied", conditions);
                conditionalContact(need.owner, "#clearTrack", unit, "@DGJF", conditions);
                conditionalContact(need.owner, "#firstQJJ", unit, "@QJJ", conditions);
                conditionalContact(need.owner, "#firstLJ", unit, "@ljBack", conditions);
            }
            return;
        }
        if (other.mapping.size() == 3) {
            if (need.target == Target.TURNOUT) {
                boolean single = type.equals("DD");
                conditionalContact(need.owner, "#firstDCJ", unit, single ? "@DCJ" : "@DCJContact", conditions);
                conditionalContact(need.owner, "#firstFCJ", unit, single ? "@FCJ" : "@FCJContact", conditions);
                return;
            }
            for (String branch : List.of("B", "C")) {
                if (!in.equals("A") && !in.equals(branch)) continue;
                var checks = new ArrayList<>(conditions);
                checks.add(read(unit, branch.equals("B") ? "@N" : "@Rpos"));
                wireContact(need, unit, in.equals("A") ? branch : "A", checks, new HashSet<>(path));
            }
        } else if (other.mapping.size() == 2) {
            if (type.equals("DX")) {
                conditions = new ArrayList<>(conditions);
                conditions.add(read(unit, "#sameTrack"));
            }
            wireContact(need, unit, in.equals("A") ? "B" : "A", conditions, path);
        }
    }

    private Object aligned(Way route) {
        var proofs = new ArrayList<Object>();
        for (var e : route.points().entrySet()) {
            boolean normal = p.normal(e.getKey()).equals(e.getValue());
            var drive = drives.get(e.getKey());
            proofs.add(
                    drive != null
                            ? read(drive, normal ? "@DBJ" : "@FBJ")
                            : read(e.getKey(), normal ? "定位表示" : "反位表示"));
        }
        return proofs.isEmpty() ? Boolean.TRUE : all(proofs.toArray());
    }

    // The YZSA does not select a destination. Exclude definitely conflicting
    // paths, but leave a route with missing point indications to the operator.
    private void guideEnemies(String signal, String aux, List<Way> entries, Map<String, String> auxiliary) {
        if (entries.isEmpty()) return;
        for (var other : auxiliary.keySet()) {
            if (signal.equals(other) || !has(other, "YA")) continue;
            var peers = p.plan.ways.values().stream()
                    .filter(w -> !w.block() && board.area().equals(w.area())
                            && other.equals(w.from()) && p.enabledRoutes.contains(w.id()))
                    .toList();
            if (peers.isEmpty()) continue;
            var conflicts = new ArrayList<Object>();
            for (var a : entries) {
                for (var b : peers) {
                    if (p.edits.enemies.contains(pair(a.id(), b.id())) || a.to().equals(b.to())
                            || !Collections.disjoint(a.tracks(), b.tracks())
                            || !Collections.disjoint(a.points().keySet(), b.points().keySet()))
                        conflicts.add(all(aligned(a), aligned(b)));
                }
            }
            if (conflicts.isEmpty()) continue;
            Object enemy = conflicts.size() == entries.size() * peers.size()
                    ? true : any(conflicts.toArray());
            // Simultaneous opposing button presses cannot both pick up YAJ.
            // An already established YAJ takes precedence over a new request.
            var claimed = any(read(auxiliary.get(other), "@YAJ"),
                    all(not(read(aux, "@YAJ")), read(element(other, "YA"), "按下")));
            connect(aux, "#enemy", all(enemy, claimed));
        }
    }

    private Object selected(Way route) {
        var picks = new ArrayList<Object>();
        for (var e : route.points().entrySet()) {
            var drive = drives.get(e.getKey());
            if (drive == null) continue;
            boolean normal = p.normal(e.getKey()).equals(e.getValue());
            picks.add(read(drive, normal ? "@DCJ" : "@FCJ"));
        }
        return picks.isEmpty() ? Boolean.TRUE : all(picks.toArray());
    }

    private Object routeLocked(Way w) {
        var head = main.get(w.from());
        var end = main.get(p.plan.terminal(w));
        if (head == null || end == null) return false;
        // The start's lock output is KJ/XJJ with the 9-line feed. The matching
        // terminal must actually receive that feed. A train terminal is not a
        // shunting ZJ. Use the endpoint selected by the installed combination.
        return routeActive(w, "lock", all(read(head, "@lock"), read(end, "@endLock"), aligned(w)));
    }

    private Object routeActive(Way w, String kind, Object requested) {
        String key = w.id() + "/" + kind;
        var existing = routeStates.get(key);
        if (existing != null) return existing;
        var qIds =
                w.tracks().stream().map(qByTrack::get).filter(Objects::nonNull).distinct().toList();
        String owner = main.get(w.from());
        if (qIds.isEmpty()) {
            // No independent Q to sustain this indication. The 9-line feed
            // drops at pickup, so use the live 11-line contacts instead.
            var end = main.get(p.plan.terminal(w));
            if (end == null) return false;
            var proved = all(read(owner, "@held"), read(owner, "@XJJ"), aligned(w),
                    read(end, "@terminal11"));
            return kind.equals("code") ? all(proved, requested) : proved;
        }
        var page =
                p.generatedField(
                        owner,
                        (kind.equals("code") ? "routeCode_" : "routeActive_")
                                + w.id().substring(0, 8),
                        kind.equals("code") ? "进路发码保持" : "进路锁闭保持",
                        true);
        // QJJ must pick up in every Q on this path before LJ drops. Keep
        // the route identity through passage, not through an unrelated track
        // occupation, a YZSA or a missing SJ. Codes additionally need a proved
        // open signal on this already locked route (11-line check).
        var initial = kind.equals("code") ? routeLocked(w)
                : all(qIds.stream().map(q -> read(q, "@QJJ")).toArray());
        var released = all(qIds.stream()
                .map(q -> all(not(read(q, "@QJJ")), not(read(q, "@ljBack")))).toArray());
        var graph = new LogicGraph();
        int[] y = {-70};
        var setNode = draw(graph, all(requested, initial), y);
        var rstNode = draw(graph, released, y);
        var state =
                graph.add(
                        Op.STATE,
                        owner,
                        page.member(),
                        Math.max(setNode.x, rstNode.x) + 200,
                        (setNode.y + rstNode.y) / 2);
        graph.wire(setNode.id, state, 0);
        graph.wire(rstNode.id, state, 1);
        SharedReads.combine(graph);
        p.edits.graphs.put(page.id(), graph);
        var contact = read(owner, page.member());
        routeStates.put(key, contact);
        return contact;
    }

    private void clearanceContacts(StationClearance clearance) {
        forkAt.forEach((site, owner) -> {
            String physical = exchanged.getOrDefault(owner, site);
            for (boolean normal : List.of(true, false)) {
                var check = clearance.forArm(physical, normal);
                if (check == null) continue;
                // A stock without a Q still has its own track relay.
                var q = qByTrack.get(check.track());
                Object proof = q == null
                        ? all(read(check.track(), "接收有效"), read(check.track(), "空闲"),
                                not(read(check.track(), "占用")))
                        : read(q, "@DGJF");
                if (!check.isolator().isEmpty()) {
                    String drive = drives.get(check.isolator());
                    if (drive == null)
                        throw new IllegalArgumentException("缺少隔开道岔 " + p.name(check.isolator()));
                    var paired = p.edits.paired.containsKey(check.isolator());
                    String contact = check.isolateNormal()
                            ? (paired ? "@N" : "@DBJF") : (paired ? "@Rpos" : "@FBJF");
                    proof = any(proof, read(drive, contact));
                }
                connect(owner, normal ? "#clearD" : "#clearR", proof);
            }
        });
    }

    private void routeConditions(Map<String, String> auxiliary) {
        String area = board.area();
        for (var e : p.station.ends.values()) {
            if (!area.equals(e.area())) continue;
            var id = e.gate();
            if (p.station.profile(id).equipment()
                    == cn.kycraft.kuayue.interlocking.design.StationDesign.BlockEquipment.AUTO_FOUR)
                connect(auxiliary.get(id), "#four", true);
        }
        for (var w : p.plan.ways.values()) {
            if (w.block() || !area.equals(w.area())) continue;
            String start = main.get(w.from()), end = main.get(p.plan.terminal(w));
            // The plan resolves receiving buttons on both through and stub stocks.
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
                if (!other) {
                    String host = child(end, "host");
                    String endKey = shuntAux.getOrDefault(host, end);
                    Object endPressed =
                            shuntAux.containsKey(host)
                                    ? any(
                                            read(end, "@asEnd"),
                                            read(shuntAux.get(host), "@1AJ"))
                                    : read(end, "@asEnd");
                    denied.computeIfAbsent(endKey, k -> new ArrayList<>())
                            .add(all(read(start, "@button"), endPressed));
                }
                connect(end, "#blocked", other ? all(requested, aligned(w)) : requested);
                continue;
            }
            if (p.shortDepartureRelease(w))
                connect(start, "#short", routeLocked(w));
            var r = p.edits.station.routes.get(w.id());
            var checks = new ArrayList<Object>();
            if (!r.guards().isEmpty() || !r.followers().isEmpty()) {
                var selection = all(requested, selected(w));
                var crossing = p.station.flanks.crossingGuards(w);
                var guards = new LinkedHashMap<>(r.guards());
                for (var g : r.guards().entrySet()) {
                    var peer = p.edits.paired.get(g.getKey());
                    if (peer != null) guards.putIfAbsent(peer, g.getValue());
                }
                for (var g : guards.entrySet()) {
                    var id = g.getKey();
                    // Transposed SDZs already select the other pair normal and check
                    // both locks on line 11. Each SDF follows its two local SJs.
                    if (crossing.contains(id)) continue;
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
                    connect(unit, g.getValue() ? "#protectR" : "#protectD", selection);
                    connect(
                            unit,
                            "#protectLock",
                            any(routeLocked(w), all(read(start, "@FKJ"), aligned(w), correct)));
                    checks.add(not(all(correct, read(id, "锁闭表示"))));
                }
                var followers = new LinkedHashMap<>(r.followers());
                for (var g : r.followers().entrySet()) {
                    var peer = p.edits.paired.get(g.getKey());
                    if (peer != null) followers.putIfAbsent(peer, g.getValue());
                }
                for (var g : followers.entrySet()) {
                    var unit = drives.get(g.getKey());
                    if (unit == null)
                        throw new IllegalArgumentException(p.name(w.id()) + " 缺少带动道岔");
                    connect(unit, g.getValue() ? "#protectR" : "#protectD", selection);
                }
            }
            for (var other : p.enabledRoutes) {
                if (!p.edits.enemies.contains(InterlockingProject.pair(w.id(), other))) continue;
                var b = p.plan.ways.get(other);
                if (!b.from().equals(w.from())) {
                    checks.add(
                            any(
                                    routeLocked(b),
                                    all(read(main.get(b.from()), "@FKJ"), selected(b))));
                }
            }
            if (!checks.isEmpty())
                connect(end, "#blocked", all(requested, aligned(w), any(checks.toArray())));
        }
    }

    /**
     * A receiving route codes toward its far departure signal. The near receiving button is
     * not that signal. Keep the selected path after the entrance signal closes behind the train.
     * Never infer a carrier from a signal name, nor use a reverse-facing boundary as an exit.
     */
    private void receivingCodes() {
        record Request(String band, String signal, Object active) {}
        var byOutput = new LinkedHashMap<String, Set<Request>>();
        for (var way : p.plan.ways.values()) {
            if (!board.area().equals(way.area())) continue;
            var end = p.station.ends.get(way.from());
            if (end == null || !p.enabledRoutes.contains(way.id())
                    || p.plan.signals.get(way.to()).kind() != SignalKind.EXIT) continue;
            if (!end.issue().isEmpty())
                throw new IllegalArgumentException(p.name(way.from()) + " · " + end.issue());
            if (end.receivingBand().isEmpty()) continue; // No surveyed mainline at this entry.
            String head = main.get(way.from());
            if (head == null) continue;
            var band = end.receivingBand();
            for (String track : way.tracks()) {
                String owner = p.sectionOf.getOrDefault(track, track);
                if (p.combinations.graph(new Page(owner, "output")) != null) continue;
                Object active =
                        routeActive(way, "code", all(read(head, "@LXJ"), read(way.from(), "开放")));
                var q = qByTrack.get(track);
                if (q != null) active = all(active, read(q, "@ljBack"));
                byOutput.computeIfAbsent(owner, k -> new LinkedHashSet<>())
                        .add(new Request(band, way.to(), active));
            }
        }
        byOutput.forEach((owner, requests) -> {
            var graph = new LogicGraph();
            int[] y = {-70};
            var out = graph.add(Op.CODE, owner, "output", 0, 0);
            for (String band : List.of("下行", "上行")) {
                for (String code : DesignTemplates.CODES) {
                    String port = code + "码条件";
                    boolean override = p.combinations.graph(new Page(owner, port)) != null;
                    if (!override && (code.equals("U2") || code.equals("U2S"))) continue;
                    var conditions = new ArrayList<Object>();
                    for (var r : requests) {
                        if (!r.band().equals(band)) continue;
                        String aspect = code.equals("HU") ? "H" : code;
                        conditions.add(all(r.active(), override ? read(owner, port)
                                : read(r.signal(), "显示 " + aspect)));
                    }
                    if (conditions.isEmpty()) continue;
                    var node = draw(graph, any(conditions.toArray()), y);
                    out.rule(band, code, node.id);
                    out.x = Math.max(out.x, node.x + 220);
                }
            }
            out.y = y[0] / 2;
            SharedReads.combine(graph);
            p.edits.graphs.put(new Page(owner, "output").id(), graph);
        });
    }

    private void install(Set<String> insideShunts, Map<String, BlockUnit> blockUnits) {
        strips();
        String area = board.area();
        var auxiliary = new HashMap<String, String>();
        p.edits.instances.forEach(
                (id, i) -> {
                    var type = p.edits.templates.get(i.template()).id;
                    if (type.equals("YX") && area.equals(deviceArea(child(id, "host"))))
                        auxiliary.put(child(id, "host"), id);
                    else if (type.equals("1LXF") || type.equals("2LXF")) {
                        String host = child(id, "host");
                        var hostSig = p.plan.signals.get(host);
                        if (hostSig != null
                                && hostSig.kind() == SignalKind.EXIT
                                && area.equals(deviceArea(host))) auxiliary.put(host, id);
                    }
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
            if (has(source, "lock")) {
                var lockBtn = element(source, "lock");
                key(drive, "#lock", lockBtn);
                var lockLights = new ArrayList<Object>();
                lockLights.add(read(drive, "#lock"));
                lockLights.add(read(source, "单锁"));
                var paired = p.edits.paired.get(source);
                if (paired != null && drives.containsKey(paired)) {
                    key(drives.get(paired), "#lock", lockBtn);
                    lockLights.add(read(paired, "单锁"));
                }
                wire(lockBtn, "点亮", any(lockLights.toArray()));
            }
        }
        for (var entry : zoneByF.entrySet()) {
            var f = entry.getKey();
            var zone = entry.getValue();
            var side = zone.id() + " ";
            var power = child(f, "power");
            if (stockLeftByF.getOrDefault(f, false)) connect(f, "#stockLeft", true);
            for (String key : List.of("TGA", "TCA", "YZSA", "ZQA", "ZRA", "ZDA", "ZFA")) {
                if (has(board.area(), side + key))
                    key(
                            Set.of("TGA", "TCA", "YZSA").contains(key) ? power : f,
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
            if (has(board.area(), side + "JCA")) {
                var jca = element(board.area(), side + "JCA");
                key(power, "#JCAA", jca);
                wire(jca, "点亮", read(power, "@JCJ2"));
                wire(jca, "鸣铃", read(power, "@bell"));
            }
            if (has(board.area(), side + "JCJ"))
                wire(element(board.area(), side + "JCJ"), "点亮", read(power, "@JCJ2"));
            for (var qEntry : qByTrack.entrySet()) {
                String trackId = qEntry.getKey();
                String qId = qEntry.getValue();
                if (!child(qId, "F").equals(f)) continue;
                var sga = element(trackId, "SGA");
                key(qId, "#SGA", sga);
                wire(sga, "点亮", all(read(f, "@ZRJ"), read(sga, "按下")));
                // ZRA + local SGA operate CJ through the Q combination itself.
            }
            if (has(board.area(), side + "3'"))
                wire(
                        element(board.area(), side + "3'"),
                        "点亮",
                        any(read(power, "@1RJJ"), read(power, "@1XCJ")));
            if (has(board.area(), side + "30\""))
                wire(
                        element(board.area(), side + "30\""),
                        "点亮",
                        any(read(power, "@2RJJ"), read(power, "@2XCJ")));
            if (has(board.area(), side + "GDA")) {
                var gda = element(board.area(), side + "GDA");
                key(f, "#restore", gda);
                wire(gda, "点亮", not(read(f, "@GDJF")));
            }
            if (has(board.area(), side + "ZFDA")) {
                var zfda = element(board.area(), side + "ZFDA");
                key(power, "#ack", zfda);
                wire(zfda, "点亮", read(power, "@ZFDJ"));
                wire(zfda, "鸣铃", read(power, "@powerBell"));
            }
            // Block YZSA if an opposing exit shares this zone or any enabled route into its tracks.
            for (var exitSig : main.keySet()) {
                if (p.plan.signals.get(exitSig).kind() != SignalKind.EXIT) continue;
                boolean relevant = zone.signals().contains(exitSig);
                if (!relevant) {
                    for (var way : p.plan.ways.values()) {
                        if (!way.block()
                                && p.enabledRoutes.contains(way.id())
                                && way.from().equals(exitSig)
                                && !Collections.disjoint(way.tracks(), zone.tracks())) {
                            relevant = true;
                            break;
                        }
                    }
                }
                if (!relevant) continue;
                var exitHead = main.get(exitSig);
                var exitAux = auxiliary.get(exitSig);
                connect(power, "#enemy", read(exitHead, "@KJ"));
                connect(power, "#enemy", read(exitHead, "@FKJ"));
                if (exitAux != null) connect(power, "#enemy", read(exitAux, "@ZJ"));
            }
        }
        // Wire DX #sameTrack, #approach, #arrived, #arrivedRear, #oppZJ, and WG #white
        var switchTracks = new HashSet<String>();
        for (var fork : p.station.flanks.forks.values())
            switchTracks.add(p.plan.spans.get(fork.toe().span()).track());
        for (var signal : main.keySet()) {
            var gate = p.plan.signals.get(signal);
            var head = main.get(signal);
            if (gate.kind() == SignalKind.SHUNT) {
                var mount = p.bus.mount(head);
                if (mount != null) {
                    var frontLeg = p.bus.topology.leg(mount.mapping.get("A"));
                    String backLegId = mount.mapping.get("B");
                    var backLeg =
                            backLegId == null || backLegId.equals("inside")
                                    ? null
                                    : p.bus.topology.leg(backLegId);
                    String frontTrack =
                            frontLeg == null ? null : p.plan.spans.get(frontLeg.span()).track();
                    String backTrack =
                            backLeg == null ? null : p.plan.spans.get(backLeg.span()).track();
                    if (frontTrack != null && frontTrack.equals(backTrack))
                        connect(head, "#sameTrack", true);
                    if (backTrack != null && p.plan.devices.containsKey(backTrack)) {
                        connect(head, "#approach", read(backTrack, "占用"));
                        connect(head, "#arrived", trainDetected(backTrack));
                        if (qByTrack.containsKey(backTrack) && !switchTracks.contains(backTrack))
                            connect(
                                    qByTrack.get(backTrack),
                                    "#white",
                                    all(read(head, "@ZJ"), not(read(head, "@rear"))));
                    } else {
                        // No independent approach circuit. Lock on opening.
                        connect(head, "#approach", true);
                    }
                    if (frontTrack != null && p.plan.devices.containsKey(frontTrack))
                        connect(head, "#arrivedRear", trainDetected(frontTrack));
                }
                for (var other : main.keySet()) {
                    if (other.equals(signal)
                            || p.plan.signals.get(other).kind() != SignalKind.SHUNT) continue;
                    var otherHead = main.get(other);
                    if (p.plan.directions.get(signal).dot(p.plan.directions.get(other)) < 0) {
                        var m1 = p.bus.mount(head);
                        var m2 = p.bus.mount(otherHead);
                        if (m1 != null && m2 != null) {
                            var l1 = p.bus.topology.leg(m1.mapping.get("A"));
                            var l2 = p.bus.topology.leg(m2.mapping.get("A"));
                            if (l1 != null
                                    && l2 != null
                                    && p.plan
                                            .spans
                                            .get(l1.span())
                                            .track()
                                            .equals(p.plan.spans.get(l2.span()).track()))
                                connect(head, "#oppZJ", read(otherHead, "@ZJ"));
                        }
                    }
                }
            } else if (gate.kind() == SignalKind.ENTRY) {
                var aux = auxiliary.get(signal);
                if (aux != null) {
                    line(aux, "#approach", signal, ChannelKey.Port.JG1, false);
                    line(head, "#arrived", signal, ChannelKey.Port.LQ1, false);
                    if (p.station.profile(signal).equipment().automatic()) {
                        line(aux, "#depart", signal, ChannelKey.Port.LQ1, false);
                        line(aux, "#second", signal, ChannelKey.Port.CLEAR2, false);
                        if (p.station.profile(signal).equipment() == StationDesign.BlockEquipment.AUTO_FOUR)
                            line(aux, "#third", signal, ChannelKey.Port.CLEAR3, false);
                    }
                    var signalZone = zoneByF.get(child(head, "F"));
                    var entryWays =
                            p.plan.ways.values().stream()
                                    .filter(
                                            w ->
                                                    !w.block()
                                                            && area.equals(w.area())
                                                            && p.enabledRoutes.contains(w.id())
                                                            && w.from().equals(signal))
                                    .toList();
                    guideEnemies(signal, aux, entryWays, auxiliary);
                    for (var exitSig : main.keySet()) {
                        if (p.plan.signals.get(exitSig).kind() != SignalKind.EXIT) continue;
                        if (p.plan.directions.get(signal).dot(p.plan.directions.get(exitSig)) >= 0)
                            continue;
                        boolean enemy =
                                signalZone != null && signalZone.signals().contains(exitSig);
                        if (!enemy) {
                            for (var exitWay : p.plan.ways.values()) {
                                if (exitWay.block()
                                        || !area.equals(exitWay.area())
                                        || !p.enabledRoutes.contains(exitWay.id())
                                        || !exitWay.from().equals(exitSig)) continue;
                                for (var entryWay : entryWays) {
                                    if (p.edits.enemies.contains(pair(entryWay.id(), exitWay.id()))
                                            || !Collections.disjoint(
                                                    entryWay.tracks(), exitWay.tracks())) {
                                        enemy = true;
                                        break;
                                    }
                                }
                                if (enemy) break;
                            }
                        }
                        if (!enemy) continue;
                        var exitHead = main.get(exitSig);
                        connect(aux, "#enemy", read(exitHead, "@KJ"));
                        connect(aux, "#enemy", read(exitHead, "@FKJ"));
                        var exitAux = auxiliary.get(exitSig);
                        if (exitAux != null) connect(aux, "#enemy", read(exitAux, "@ZJ"));
                    }
                }
                for (var w : p.plan.ways.values()) {
                    if (w.block() || !w.from().equals(signal) || !p.enabledRoutes.contains(w.id()))
                        continue;
                    for (var entrySl : shuntLights.entrySet()) {
                        String s = entrySl.getKey();
                        if (p.plan.directions.get(signal).dot(p.plan.directions.get(s)) <= 0)
                            continue;
                        var shuntMount = p.bus.mount(main.get(s));
                        if (shuntMount == null) continue;
                        var frontLeg = p.bus.topology.leg(shuntMount.mapping.get("A"));
                        if (frontLeg != null && w.spans().contains(frontLeg.span()))
                            connect(entrySl.getValue(), "#dark", read(head, "@LXJ"));
                    }
                }
            }
        }
        for (var dx : insideShunts) connect(dx, "#inside", true);
        routeConditions(auxiliary);
        receivingCodes();
        wireBlocks(auxiliary, blockUnits);
        wireDirectionPorts(auxiliary, blockUnits);
        connectInputs();
    }

    private void connectInputs() {
        keys.forEach((owner, buttons) -> buttons.forEach((pin, ids) -> {
            Object pressed = any(ids.stream().map(b -> read(b, "按下")).toArray());
            if (denied.containsKey(owner) && (pin.equals("#LA") || pin.equals("#DA")))
                pressed = all(pressed, not(any(denied.get(owner).toArray())));
            connect(owner, pin, pressed);
        }));
        contacts.forEach((owner, pins) -> pins.forEach((pin, terms) -> {
            var page = new Page(owner, pin);
            var input = p.combinations.inputs.get(page.id());
            if (input == null || input.hidden())
                throw new IllegalArgumentException(p.name(owner) + " 未声明 " + pin);
            var connection = result(owner, pin, input.all() ? all(terms.toArray()) : any(terms.toArray()));
            var existing = p.combinations.graph(page);
            if (existing != null)
                connection = InputCircuit.join(page, input.all(), existing, connection);
            if (p.edits.graphs.putIfAbsent(page.id(), connection) != null)
                throw new IllegalArgumentException("已有接线 " + p.name(owner) + " " + pin);
        }));
    }

    private String gateDimension(String area) {
        for (var doc : p.sheets)
            if (doc.id().toString().equals(area) && !doc.dimension().isBlank())
                return doc.dimension();
        return "minecraft:overworld";
    }

    private void line(String owner, String pin, String gate, ChannelKey.Port port, boolean tx) {
        var terminal = p.station.terminal(gate);
        var channel =
                ChannelKey.terminal(
                        gateDimension(p.station.ends.get(gate).area()),
                        terminal.id(),
                        port,
                        tx ? ChannelKey.Direction.TX : ChannelKey.Direction.RX);
        p.edits.externalBindings.put(
                new Page(owner, pin).id(),
                new ExternalBinding(
                        channel,
                        tx,
                        !tx && port != ChannelKey.Port.AXLE,
                        true,
                        terminal.id().toString()));
    }

    private void wireDirectionPorts(
            Map<String, String> auxiliary, Map<String, BlockUnit> blockUnits) {
        String area = board.area();
        for (var entry : p.plan.signals.entrySet()) {
            String gateId = entry.getKey();
            var gate = entry.getValue();
            if (!gate.entry() || gate.terminal() == null) continue;
            var dev = p.plan.devices.get(gateId);
            if (dev == null || !area.equals(dev.area()) || p.plan.external.contains(gateId))
                continue;
            var profile = p.station.profile(gateId);
            var use = profile.use();
            var unit = blockUnits == null ? null : blockUnits.get(gateId);
            var entryHead = main.get(gateId);
            var entryAux = auxiliary.get(gateId);
            Object entryOpen =
                    entryHead == null
                            ? Boolean.FALSE
                            : entryAux == null
                                    ? read(entryHead, "@LXJ")
                                    : any(read(entryHead, "@LXJ"), read(entryAux, "@YXJ"));
            Object expr;
            if (profile.directionCircuit()) {
                if (entryAux == null || entryHead == null) continue;
                var source = "block/" + gateId;
                var locks = p.plan.ways.values().stream()
                        .filter(w -> !w.block() && w.to().equals(gateId)
                                && p.enabledRoutes.contains(w.id()) && area.equals(w.area())
                                && p.plan.signals.get(w.from()).kind() != SignalKind.SHUNT)
                        .map(this::routeLocked).toList();
                Object locked = locks.isEmpty() ? false : any(locks.toArray());
                connect(entryAux, "#fsj", not(locked));
                for (var pin : TerminalPorts.directionPins(profile))
                    line(entryAux, pin.member(), gateId, pin.port(), pin.direction() == ChannelKey.Direction.TX);
                // The departure end terminates the 11 line. Do not inhibit the 8/9
                // line checks needed to establish FSJ in the first place.
                connect(entryHead, "#free11", all(locked, read(entryAux, "#kxj"),
                        read(entryAux, "#send"), not(read(entryAux, "#receive"))));
                if (profile.reverseDeparture()) {
                    key(entryAux, "#allowChange", element(source, "YGFA"));
                }
                key(entryAux, "#totalAux", element(source, "ZFZA"));
                key(entryAux, "#receiveAux", element(source, "JFA"));
                key(entryAux, "#sendAux", element(source, "FFA"));
                expr = read(entryAux, "#receive");
                wire(element(source, "JQD"), "点亮", expr);
                wire(element(source, "FQD"), "点亮", read(entryAux, "#send"));
                wire(element(source, "JQD_R"), "点亮", not(read(entryAux, "#supervision")));
                wire(element(source, "FZD"), "点亮", read(element(source, "ZFZA"), "按下"));
            } else if (!profile.reverse() && use == StationDesign.Use.IN) {
                expr = Boolean.TRUE;
            } else if (!profile.reverse() && use == StationDesign.Use.OUT) {
                expr = Boolean.FALSE;
            } else if (unit != null && unit.kind().d64()) {
                String b2 = unit.secondary();
                expr =
                        use == StationDesign.Use.IN
                                ? not(read(b2, "@ZKJ"))
                                : any(read(b2, "@TJJ"), read(b2, "@TCJ"), entryOpen);
            } else if (use == StationDesign.Use.IN) {
                expr = Boolean.TRUE;
            } else if (use == StationDesign.Use.OUT || use == StationDesign.Use.BOTH) {
                expr = entryOpen;
            } else {
                expr = Boolean.FALSE;
            }
            wire(gateId, LinePorts.DIR_FEEDBACK, expr);
        }
    }

    static void cabinet(InterlockingProject p, Map<String, BlockUnit> units) {
        var w = new StationWiring6502(p, null, Map.of(), Map.of(), Map.of(), Map.of());
        units.forEach((gate, unit) -> {
            var b1 = unit.primary();
            var b2 = unit.secondary();
            w.cabinetInput(gate, b1, "#approach");
            for (var pin : List.of("#fua", "#sga", "#lock", "#gd", "#firstOcc"))
                w.cabinetInput(gate, b1, pin);
            if (unit.b3().isEmpty()) w.cabinetInput(gate, b1, "#bsa");
            for (var pin : List.of("#fsbjClear", "#jsbjSet", "#jsbjHold"))
                w.cabinetInput(gate, b2, pin);
            if (unit.kind().axle()) w.cabinetInput(gate, unit.axle(), "#fla");
            w.wireD64(gate, unit, read(b2, "@JSBJ"), read(b1, "#lock"));
        });
        w.connectInputs();
    }

    private void cabinetInput(String gate, String owner, String pin) {
        var id = p.station.terminal(gate).id();
        var channel = ChannelKey.device(gateDimension(p.station.ends.get(gate).area()),
                "cbi_64d:" + id, pin.substring(1));
        p.edits.externalBindings.put(new Page(owner, pin).id(),
                new ExternalBinding(channel, false, true, true, id.toString()));
    }

    private void wireD64(String gateId, BlockUnit unit, Object entryOpen, Object departing) {
        String b1 = unit.primary(), b2 = unit.secondary(), axle = unit.axle(), b3 = unit.b3();
        String source = "block/" + gateId;
        connect(b1, "#linePosOut", read(b1, "@ZDJ"));
        connect(b1, "#lineNegOut", read(b1, "@FDJ"));
        line(b1, "#linePosOut", gateId, ChannelKey.Port.POS, true);
        line(b1, "#lineNegOut", gateId, ChannelKey.Port.NEG, true);
        line(b2, "#linePosIn", gateId, ChannelKey.Port.POS, false);
        line(b2, "#lineNegIn", gateId, ChannelKey.Port.NEG, false);
        if (unit.kind().axle()) {
            for (var code : List.of("axleHealthy", "axleClear", "axleOccupied"))
                line(axle, "#" + code, gateId, ChannelKey.Port.AXLE, false);
            connect(b1, "#available", read(axle, "@QZJ"));
            connect(b1, "#autoRelease", true);
            connect(b1, "#whole", read(axle, "@complete"));
            connect(
                    axle,
                    "#cycle",
                    any(read(b2, "@TCJ"), read(b2, "@ZKJ"), read(b1, "@ACK_SENT")));
            connect(axle, "#reset", read(b2, "@FUJ"));
            connect(
                    axle,
                    "#returned",
                    all(
                            read(b2, "@ZKJ"),
                            read(b1, "@DEP_SENT"),
                            entryOpen,
                            read(b1, "#approach")));
            connect(axle, "#inside", read(b1, "#firstOcc"));
            connect(axle, "#unlocked", not(read(b2, "@JSBJ")));
            connect(b1, "#returnProof", read(axle, "@returnProof"));
        }
        if (!b3.isEmpty()) {
            connect(b1, "#autoConflict", true);
            connect(b3, "#departRoute", departing);
            connect(b3, "#request", read(b2, "@TJJ"));
            connect(b3, "#idle", read(b1, "@BSJ"));
            connect(b3, "#ack", read(b1, "@RECEIPT"));
            connect(b3, "#open", read(b1, "@KTJ"));
            connect(b3, "#reset", read(b2, "@FUJ"));
            connect(b3, "#conflict", read(b2, "@CTJ"));
            connect(b3, "#clear", read(axle, "@QZJ"));
            connect(b1, "#bsa", read(b3, "@press"));
            connect(b1, "#direction", read(b3, "@FQJ"));
            if (board != null) {
                wire(element(source, "FQD"), "点亮", read(b3, "@FQJ"));
                wire(element(source, "JQD"), "点亮", read(b3, "@JQJ"));
            }
        }
    }

    private void wireBlocks(Map<String, String> auxiliary, Map<String, BlockUnit> blockUnits) {
        if (blockUnits == null || blockUnits.isEmpty()) return;
        String area = board.area();

        for (var entry : blockUnits.entrySet()) {
            String gateId = entry.getKey();
            var unit = entry.getValue();
            var end = p.station.ends.get(gateId);
            if (end == null) continue;
            String source = "block/" + gateId;

            // Gather first inward track section.
            var site = p.plan.sites.get(gateId);
            var entryWays =
                    p.plan.ways.values().stream()
                            .filter(
                                    w ->
                                            !w.block()
                                                    && area.equals(w.area())
                                                    && w.from().equals(gateId)
                                                    && !w.tracks().isEmpty())
                            .toList();
            var firstTracks = new LinkedHashSet<String>();
            var firstQs = new LinkedHashSet<String>();
            for (var ew : entryWays) {
                String t0 = ew.tracks().getFirst();
                firstTracks.add(t0);
                if (qByTrack.containsKey(t0)) firstQs.add(qByTrack.get(t0));
            }
            if (site != null)
                for (var leg : p.bus.topology.legs(site).values()) {
                    var span = p.plan.spans.get(leg.span());
                    if (area.equals(span.area())) {
                        firstTracks.add(span.track());
                        if (qByTrack.containsKey(span.track()))
                            firstQs.add(qByTrack.get(span.track()));
                    }
                }
            var depWays =
                    p.plan.ways.values().stream()
                            .filter(
                                    w ->
                                            !w.block()
                                                    && area.equals(w.area())
                                                    && p.enabledRoutes.contains(w.id())
                                                    && w.to().equals(gateId))
                            .toList();

            var entryHead = main.get(gateId);
            var entryAux = auxiliary.get(gateId);
            var kind = unit.kind();
            var a = unit.primary();
            var axle = unit.axle();
            var b3 = unit.b3();
            Object entryOpen =
                    entryAux == null
                            ? read(entryHead, "@LXJ")
                            : any(read(entryHead, "@LXJ"), read(entryAux, "@YXJ"));
            line(a, "#approach", gateId, ChannelKey.Port.JG1, false);
            for (var track : firstTracks) {
                connect(a, "#gd", read(track, "空闲"));
                connect(a, "#firstOcc", trainDetected(track));
            }
            var locks = new ArrayList<Object>();
            for (var q : firstQs) locks.add(not(read(q, "@SJ")));
            var deps = new ArrayList<Object>();
            for (var w : depWays) {
                var head = main.get(w.from());
                if (head == null) continue;
                if (p.plan.signals.get(w.from()).kind() != SignalKind.SHUNT)
                    deps.add(routeLocked(w));
            }
            Object departing = deps.isEmpty() ? false : any(deps.toArray());
            if (kind.axle()) {
                key(axle, "#fla", element(source, "FLA"));
                if (!kind.d64())
                    for (var code : List.of("axleHealthy", "axleClear", "axleOccupied"))
                        line(axle, "#" + code, gateId, ChannelKey.Port.AXLE, false);
                wire(element(source, "BAND_R"), "点亮", read(axle, "@bandRed"));
                wire(element(source, "BAND_W"), "点亮", read(axle, "@bandWhite"));
                wire(element(source, "GZD"), "点亮", read(axle, "@fault"));
            }
            if (kind.d64()) {
                String b1 = unit.primary(), b2 = unit.secondary();
                // TD5 independent block panel buttons & lamps (never attached to entry repeater).
                if (b3.isEmpty()) key(b1, "#bsa", Td5Layout.elementId(area, source, "BSA"));
                key(b1, "#fua", Td5Layout.elementId(area, source, "FUA"));
                key(b1, "#sga", Td5Layout.elementId(area, source, "SGA"));
                wire(Td5Layout.elementId(area, source, "FBD_Y"), "点亮", read(b1, "@FBD_Y"));
                wire(Td5Layout.elementId(area, source, "FBD_G"), "点亮", read(b1, "@FBD_G"));
                wire(Td5Layout.elementId(area, source, "FBD_R"), "点亮", read(b1, "@FBD_R"));
                wire(Td5Layout.elementId(area, source, "JBD_Y"), "点亮", read(b1, "@JBD_Y"));
                wire(Td5Layout.elementId(area, source, "JBD_G"), "点亮", read(b1, "@JBD_G"));
                wire(Td5Layout.elementId(area, source, "JBD_R"), "点亮", read(b1, "@JBD_R"));
                wire(Td5Layout.elementId(area, source, "JGD"), "点亮", read(b1, "@JGD"));
                if (b3.isEmpty())
                    wire(Td5Layout.elementId(area, source, "BSA"), "鸣铃", read(b1, "@bell"));

                // Interface 1: JSBJ (approach occupied + entry/guide open; held until first Q
                // unlocks).
                var jsbj =
                        all(
                                entryOpen,
                                read(b1, "#approach"),
                                read(b1, "#gd"),
                                not(read(b1, "#firstOcc")));
                connect(b2, "#jsbjSet", jsbj);
                locks.add(jsbj);
                connect(b2, "#jsbjHold", any(locks.toArray()));
                connect(b2, "#fsbjClear", not(departing));
                connect(b1, "#lock", departing);
                wireD64(gateId, unit, entryOpen, departing);
                connect(entryHead, "#free11", read(b1, "@permit"));
            } else {
                boolean send = kind.send();
                key(a, "#button", element(source, send ? "YGA" : "FUA"));
                connect(a, "#departRoute", departing);
                connect(a, "#entry", entryOpen);
                if (!locks.isEmpty()) connect(a, "#hold", any(locks.toArray()));
                connect(a, "#lineOut", read(a, "@send"));
                line(
                        a,
                        "#lineOut",
                        gateId,
                        send ? ChannelKey.Port.DEPART : ChannelKey.Port.RESTORE,
                        true);
                line(
                        a,
                        "#lineIn",
                        gateId,
                        send ? ChannelKey.Port.RESTORE : ChannelKey.Port.DEPART,
                        false);
                if (send) connect(entryHead, "#free11", read(a, "@permit"));
                wire(element(source, "OPEN"), "点亮", read(a, "@ready"));
                wire(element(source, "LOCKED"), "点亮", read(a, "@occupied"));
            }
        }
    }
}
