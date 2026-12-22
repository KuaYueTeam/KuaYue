package cn.kycraft.kuayue.interlocking.design;

import static cn.kycraft.kuayue.interlocking.design.CombinationTemplate.*;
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

    private final Map<String, Contact> routeStates = new HashMap<>();
    private final Map<String, SwitchZone> zoneByF;
    private final Map<String, Boolean> stockLeftByF;
    private final Map<String, String> stockByExit;
    private final Map<String, String> shuntLights;
    private final Map<String, String> neighborChannelKeys;
    private final Map<String, List<String>> approachTracks;

    private StationWiring6502(
            InterlockingProject project,
            Td5Layout board,
            Map<String, SwitchZone> zoneByF,
            Map<String, Boolean> stockLeftByF,
            Map<String, String> stockByExit,
            Map<String, String> shuntLights,
            Map<String, String> neighborChannelKeys,
            Map<String, List<String>> approachTracks) {
        this.p = project;
        this.board = board;
        this.zoneByF = zoneByF;
        this.stockLeftByF = stockLeftByF;
        this.stockByExit = stockByExit;
        this.shuntLights = shuntLights;
        this.neighborChannelKeys = neighborChannelKeys;
        this.approachTracks = approachTracks;
    }

    public record Indication(
            String signal, String outlet, String title, boolean indicated, List<Way> paths) {}

    public record BlockUnit(Td5Layout.BlockKind kind, String primary, String secondary) {}

    public static void connect(
            InterlockingProject project,
            Td5Layout board,
            Map<String, SwitchZone> zoneByF,
            Map<String, Boolean> stockLeftByF,
            Map<String, String> stockByExit,
            List<Indication> indications,
            Set<String> insideShunts,
            Map<String, String> shuntLights,
            Map<String, BlockUnit> blockUnits) {
        connect(
                project,
                board,
                zoneByF,
                stockLeftByF,
                stockByExit,
                indications,
                insideShunts,
                shuntLights,
                blockUnits,
                Map.of(),
                Map.of());
    }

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
            Map<String, String> neighborChannelKeys,
            Map<String, List<String>> approachTracks) {
        var installer =
                new StationWiring6502(
                        project,
                        board,
                        zoneByF,
                        stockLeftByF,
                        stockByExit,
                        shuntLights,
                        neighborChannelKeys,
                        approachTracks);
        installer.index();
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
            var drive = drives.get(e.getKey());
            proofs.add(
                    drive != null
                            ? read(drive, normal ? "@DBJ" : "@FBJ")
                            : read(e.getKey(), normal ? "定位表示" : "反位表示"));
        }
        return proofs.isEmpty() ? Boolean.TRUE : all(proofs.toArray());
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

    private Object routeActive(Way w, String kind, Object requested) {
        String key = w.id() + "/" + kind;
        var existing = routeStates.get(key);
        if (existing != null) return existing;
        var qIds =
                w.tracks().stream().map(qByTrack::get).filter(Objects::nonNull).distinct().toList();
        if (qIds.isEmpty()) return read(main.get(w.from()), "@held");
        String owner = main.get(w.from());
        var page =
                p.create(
                        owner,
                        (kind.equals("code") ? "routeCode_" : "routeActive_")
                                + w.id().substring(0, 8),
                        kind.equals("code") ? "进路发码保持" : "进路锁闭保持",
                        true);
        var anyLocked = any(qIds.stream().map(qId -> not(read(qId, "@SJ"))).toArray());
        var anyBusy =
                any(
                        qIds.stream()
                                .map(qId -> any(not(read(qId, "@SJ")), not(read(qId, "@DGJF"))))
                                .toArray());
        var graph = new LogicGraph();
        int[] y = {-70};
        var setNode = draw(graph, all(requested, aligned(w), anyLocked), y);
        var rstNode = draw(graph, not(anyBusy), y);
        var state =
                graph.add(
                        Op.STATE,
                        owner,
                        page.member(),
                        Math.max(setNode.x, rstNode.x) + 200,
                        (setNode.y + rstNode.y) / 2);
        graph.wire(setNode.id, state, 0);
        graph.wire(rstNode.id, state, 1);
        p.edits.graphs.put(page.id(), graph);
        var contact = read(owner, page.member());
        routeStates.put(key, contact);
        return contact;
    }

    private List<String> foulingTracks(Way w) {
        var adj = new ArrayList<String>();
        for (var entry : w.points().entrySet()) {
            var fork = p.station.flanks.forks.get(entry.getKey());
            if (fork == null) continue;
            for (var leg : List.of(fork.normal(), fork.reverse())) {
                String startTrack = p.plan.spans.get(leg.span()).track();
                String curSite = p.plan.sites.get(entry.getKey());
                var curLeg = leg;
                double dist = 0;
                var seen = new HashSet<String>();
                while (curLeg != null && dist < 4.0 && seen.add(curLeg.span())) {
                    var span = p.plan.spans.get(curLeg.span());
                    var line = span.line();
                    for (int i = 1; i < line.size(); i++)
                        dist += line.get(i - 1).distanceTo(line.get(i));
                    if (dist >= 4.0) break;
                    var ends = p.plan.ends.get(curLeg.span());
                    curSite = curSite.equals(ends.a()) ? ends.b() : ends.a();
                    var legs = p.bus.topology.legs(curSite);
                    if (legs.size() != 2) break;
                    String prevSpan = curLeg.span();
                    var nextLeg =
                            legs.values().stream()
                                    .filter(l -> !l.span().equals(prevSpan))
                                    .findFirst()
                                    .orElse(null);
                    if (nextLeg == null) break;
                    String nextTrack = p.plan.spans.get(nextLeg.span()).track();
                    if (!nextTrack.equals(startTrack)) {
                        if (!w.tracks().contains(nextTrack) && qByTrack.containsKey(nextTrack))
                            adj.add(qByTrack.get(nextTrack));
                        break;
                    }
                    curLeg = nextLeg;
                }
            }
        }
        return adj;
    }

    private void routeConditions(Map<String, String> auxiliary) {
        String area = board.area();
        for (var e : p.station.ends.values()) {
            if (!area.equals(e.area())) continue;
            var id = e.gate();
            if (p.station.profile(id).block()
                    == cn.kycraft.kuayue.interlocking.design.StationDesign.Block.FOUR)
                bind(auxiliary.get(id), "#four", true);
        }
        for (var w : p.plan.ways.values()) {
            if (w.block() || !area.equals(w.area())) continue;
            String start = main.get(w.from()), end = main.get(p.plan.terminal(w));
            // Surveyed arrivals end at the far exit. The receiving button and
            // the terminal of the selection network sit at the near end of the stock.
            if (start != null
                    && end != null
                    && p.plan.signals.get(w.from()).entry()
                    && p.plan.signals.get(w.to()).kind() == SignalKind.EXIT
                    && stockByExit.containsKey(w.to())
                    && w.tracks().contains(stockByExit.get(w.to()))) {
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
                bind(end, "#blocked", other ? all(requested, aligned(w)) : requested);
                continue;
            }
            var r = p.edits.station.routes.get(w.id());
            var checks = new ArrayList<Object>();
            if (!r.guards().isEmpty() || !r.followers().isEmpty()) {
                var selection = all(requested, selected(w));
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
                    bind(unit, g.getValue() ? "#protectR" : "#protectD", selection);
                    bind(
                            unit,
                            "#protectLock",
                            any(routeActive(w, "lock", requested), all(requested, aligned(w), correct)));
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
                    bind(unit, g.getValue() ? "#protectR" : "#protectD", selection);
                }
            }
            for (String adjQ : foulingTracks(w)) checks.add(not(read(adjQ, "@DGJF")));
            for (var other : p.enabledRoutes) {
                if (!p.edits.enemies.contains(InterlockingProject.pair(w.id(), other))) continue;
                var b = p.plan.ways.get(other);
                if (!b.from().equals(w.from())) {
                    var bReq =
                            any(
                                    read(main.get(b.from()), "@start"),
                                    read(main.get(b.from()), "@FKJ"),
                                    read(main.get(b.from()), "@KJ"));
                    checks.add(
                            any(
                                    routeActive(b, "lock", bReq),
                                    all(read(main.get(b.from()), "@FKJ"), selected(b))));
                }
            }
            if (!checks.isEmpty())
                bind(end, "#blocked", all(requested, aligned(w), any(checks.toArray())));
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
            if (end == null || end.receivingBand().isEmpty() || !p.enabledRoutes.contains(way.id())
                    || p.plan.signals.get(way.to()).kind() != SignalKind.EXIT) continue;
            String head = main.get(way.from());
            if (head == null) continue;
            var band = end.receivingBand();
            for (String track : way.tracks()) {
                String owner = p.sectionOf.getOrDefault(track, track);
                if (p.combinations.graph(new Page(owner, "output")) != null) continue;
                Object active =
                        routeActive(way, "code", all(read(head, "@LXJ"), read(way.from(), "开放")));
                var q = qByTrack.get(track);
                if (q != null) active = all(active, not(read(q, "@SJ")));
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
            if (stockLeftByF.getOrDefault(f, false)) bind(f, "#stockLeft", true);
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
            if (has(board.area(), side + "SGA")) {
                var sga = element(board.area(), side + "SGA");
                for (var qId : qByTrack.values())
                    if (child(qId, "F").equals(f)) key(qId, "#SGA", sga);
                wire(sga, "点亮", all(read(f, "@ZRJ"), read(sga, "按下")));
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
                bind(power, "#enemy", read(exitHead, "@KJ"));
                bind(power, "#enemy", read(exitHead, "@FKJ"));
                if (exitAux != null) bind(power, "#enemy", read(exitAux, "@ZJ"));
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
                        bind(head, "#sameTrack", true);
                    if (backTrack != null && p.plan.devices.containsKey(backTrack)) {
                        bind(head, "#approach", read(backTrack, "占用"));
                        bind(head, "#arrived", read(backTrack, "占用"));
                        if (qByTrack.containsKey(backTrack) && !switchTracks.contains(backTrack))
                            bind(
                                    qByTrack.get(backTrack),
                                    "#white",
                                    all(read(head, "@ZJ"), not(read(head, "@rear"))));
                    }
                    if (frontTrack != null && p.plan.devices.containsKey(frontTrack))
                        bind(head, "#arrivedRear", read(frontTrack, "占用"));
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
                                bind(head, "#oppZJ", read(otherHead, "@ZJ"));
                        }
                    }
                }
            } else if (gate.kind() == SignalKind.ENTRY) {
                var aux = auxiliary.get(signal);
                if (aux != null) {
                    var approachIds =
                            new LinkedHashSet<>(approachTracks.getOrDefault(signal, List.of()));
                    var site = p.plan.sites.get(signal);
                    if (site != null) {
                        for (var leg : p.bus.topology.legs(site).values()) {
                            String track = p.plan.spans.get(leg.span()).track();
                            if (!qByTrack.containsKey(track)
                                    && !ends.containsKey(track)
                                    && p.plan.devices.containsKey(track))
                                approachIds.add(track);
                        }
                    }
                    for (String track : approachIds) {
                        bind(aux, "#approach", read(track, "占用"));
                        bind(aux, "#depart", read(track, "占用"));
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
                        bind(aux, "#enemy", read(exitHead, "@KJ"));
                        bind(aux, "#enemy", read(exitHead, "@FKJ"));
                        var exitAux = auxiliary.get(exitSig);
                        if (exitAux != null) bind(aux, "#enemy", read(exitAux, "@ZJ"));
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
                            bind(entrySl.getValue(), "#dark", read(head, "@LXJ"));
                    }
                }
            }
        }
        for (var dx : insideShunts) keys.computeIfAbsent(dx, k -> new LinkedHashMap<>());
        routeConditions(auxiliary);
        receivingCodes();
        wireBlocks(auxiliary, blockUnits);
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
                                        var input =
                                                p.combinations.inputs.get(
                                                        new Page(target, pin).id());
                                        var root =
                                                draw(
                                                        g,
                                                        input != null && input.all()
                                                                ? all(items.toArray())
                                                                : any(items.toArray()),
                                                        y);
                                        out.x = Math.max(out.x, root.x + 220);
                                        g.wire(root.id, out, slot);
                                    });
                    p.edits.graphs.put(page.id(), g);
                });
    }

    private String gateDimension(String area) {
        for (var doc : p.sheets)
            if (doc.id().toString().equals(area) && !doc.dimension().isBlank())
                return doc.dimension();
        return "minecraft:overworld";
    }

    private String gateChannelId(String gateId) {
        var gate = p.plan.signals.get(gateId);
        if (gate == null) return "";
        return gate.point().key() + (gate.forward() ? "+" : "-");
    }

    private Object anyLocked(Way w) {
        var sj = new ArrayList<Object>();
        for (var track : w.tracks()) {
            var q = qByTrack.get(track);
            if (q != null) sj.add(read(q, "@SJ"));
        }
        return sj.isEmpty() ? true : not(all(sj.toArray()));
    }

    private void wireBlocks(Map<String, String> auxiliary, Map<String, BlockUnit> blockUnits) {
        if (blockUnits == null || blockUnits.isEmpty()) return;
        String area = board.area();
        String dim = gateDimension(area);

        for (var entry : blockUnits.entrySet()) {
            String gateId = entry.getKey();
            var unit = entry.getValue();
            var end = p.station.ends.get(gateId);
            if (end == null) continue;
            String localKey = gateChannelId(gateId);
            String remoteKey =
                    neighborChannelKeys.getOrDefault(
                            gateId,
                            end.neighborGate().isBlank() ? "" : gateChannelId(end.neighborGate()));
            String source = "block/" + gateId;

            // Gather approach tracks outside this entry signal and first inward track section.
            var approachIds =
                    new LinkedHashSet<>(approachTracks.getOrDefault(gateId, List.of()));
            var site = p.plan.sites.get(gateId);
            if (site != null) {
                for (var leg : p.bus.topology.legs(site).values()) {
                    String track = p.plan.spans.get(leg.span()).track();
                    if (!qByTrack.containsKey(track)
                            && !ends.containsKey(track)
                            && p.plan.devices.containsKey(track))
                        approachIds.add(track);
                }
            }
            var approaches = new ArrayList<Object>();
            for (String track : approachIds) approaches.add(read(track, "占用"));
            var entryWays =
                    p.plan.ways.values().stream()
                            .filter(
                                    w ->
                                            !w.block()
                                                    && area.equals(w.area())
                                                    && p.enabledRoutes.contains(w.id())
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
            if (unit.kind() == Td5Layout.BlockKind.SEMI) {
                String b1 = unit.primary(), b2 = unit.secondary();
                // TD5 independent block panel buttons & lamps (never attached to entry repeater).
                key(b1, "#bsa", Td5Layout.elementId(area, source, "BSA"));
                key(b1, "#fua", Td5Layout.elementId(area, source, "FUA"));
                key(b1, "#sga", Td5Layout.elementId(area, source, "SGA"));
                wire(Td5Layout.elementId(area, source, "FBD_Y"), "点亮", read(b1, "@FBD_Y"));
                wire(Td5Layout.elementId(area, source, "FBD_G"), "点亮", read(b1, "@FBD_G"));
                wire(Td5Layout.elementId(area, source, "FBD_R"), "点亮", read(b1, "@FBD_R"));
                wire(Td5Layout.elementId(area, source, "JBD_Y"), "点亮", read(b1, "@JBD_Y"));
                wire(Td5Layout.elementId(area, source, "JBD_G"), "点亮", read(b1, "@JBD_G"));
                wire(Td5Layout.elementId(area, source, "JBD_R"), "点亮", read(b1, "@JBD_R"));
                wire(Td5Layout.elementId(area, source, "JGD"), "点亮", read(b1, "@JGD"));
                wire(Td5Layout.elementId(area, source, "BSA"), "鸣铃", read(b1, "@bell"));

                // Interface 1: JSBJ (approach occupied + entry/guide open; held until first Q unlocks).
                Object entryOpen =
                        entryAux != null
                                ? any(read(entryHead, "@LXJ"), read(entryAux, "@YXJ"))
                                : read(entryHead, "@LXJ");
                if (!approaches.isEmpty()) {
                    Object occ = any(approaches.toArray());
                    Object jsbjSet = all(entryOpen, occ);
                    bind(b1, "#approach", occ);
                    bind(b2, "#jsbjSet", jsbjSet);
                    var holdParts = new ArrayList<Object>();
                    holdParts.add(jsbjSet);
                    for (String qId : firstQs) holdParts.add(not(read(qId, "@SJ")));
                    bind(b2, "#jsbjHold", any(holdParts.toArray()));
                }
                // Interface 3: GDJ (first inward track clear, gated inside B1 by ZKJ | TCJ).
                for (String t0 : firstTracks) bind(b1, "#gd", read(t0, "空闲"));
                // Interface 2: FSBJ (normally UP; drops on locked train departure; stays UP for shunting).
                for (var dw : depWays) {
                    var exitHead = main.get(dw.from());
                    if (exitHead == null) continue;
                    var depParts = new ArrayList<Object>();
                    depParts.add(aligned(dw));
                    depParts.add(any(read(exitHead, "@LKJ"), read(exitHead, "@LXJ")));
                    depParts.add(not(read(exitHead, "@DXJ")));
                    depParts.add(anyLocked(dw));
                    bind(b2, "#fsbjClear", not(all(depParts.toArray())));
                }
                // Interface 6: Line-11 terminal return on entryHead (#free11) <- KTJ & !XZJ (never #dark!).
                // On departure (exit -> gate), gate's LXZ is the @endpoint supplying %十五线:A:11;
                // on arrival (gate -> exit), gate is start (@endpoint OFF) so arrival stays unblocked.
                if (entryHead != null) bind(entryHead, "#free11", read(b1, "@permit"));
                // 4 directed interstation line channels (requireLinked = true).
                var chPosOut =
                        remoteKey.isEmpty()
                                ? ChannelKey.pendingDirected(dim, localKey, "64d_pos")
                                : ChannelKey.directed(dim, localKey, remoteKey, "64d_pos");
                var chNegOut =
                        remoteKey.isEmpty()
                                ? ChannelKey.pendingDirected(dim, localKey, "64d_neg")
                                : ChannelKey.directed(dim, localKey, remoteKey, "64d_neg");
                var chPosIn =
                        remoteKey.isEmpty()
                                ? ChannelKey.pendingDirected(dim, localKey, "64d_pos_in")
                                : ChannelKey.directed(dim, remoteKey, localKey, "64d_pos");
                var chNegIn =
                        remoteKey.isEmpty()
                                ? ChannelKey.pendingDirected(dim, localKey, "64d_neg_in")
                                : ChannelKey.directed(dim, remoteKey, localKey, "64d_neg");
                bind(b1, "#linePosOut", read(b1, "@ZDJ"));
                bind(b1, "#lineNegOut", read(b1, "@FDJ"));
                p.edits.externalBindings.put(
                        new Page(b1, "#linePosOut").id(),
                        new ExternalBinding(chPosOut, true, false, true, ""));
                p.edits.externalBindings.put(
                        new Page(b1, "#lineNegOut").id(),
                        new ExternalBinding(chNegOut, true, false, true, ""));
                p.edits.externalBindings.put(
                        new Page(b2, "#linePosIn").id(),
                        new ExternalBinding(chPosIn, false, true, true, ""));
                p.edits.externalBindings.put(
                        new Page(b2, "#lineNegIn").id(),
                        new ExternalBinding(chNegIn, false, true, true, ""));
            } else {
                String azb = unit.primary();
                key(azb, "#fla", Td5Layout.elementId(area, source, "FLA"));
                wire(Td5Layout.elementId(area, source, "BAND_R"), "点亮", read(azb, "@bandRed"));
                wire(Td5Layout.elementId(area, source, "BAND_W"), "点亮", read(azb, "@bandWhite"));
                wire(Td5Layout.elementId(area, source, "FQD"), "点亮", read(azb, "@dirOut"));
                wire(Td5Layout.elementId(area, source, "JQD"), "点亮", read(azb, "@dirIn"));
                wire(Td5Layout.elementId(area, source, "GZD"), "点亮", read(azb, "@fault"));

                for (var dw : depWays) {
                    var exitHead = main.get(dw.from());
                    if (exitHead == null) continue;
                    var depParts = new ArrayList<Object>();
                    depParts.add(aligned(dw));
                    depParts.add(any(read(exitHead, "@LKJ"), read(exitHead, "@LXJ")));
                    depParts.add(not(read(exitHead, "@DXJ")));
                    depParts.add(anyLocked(dw));
                    bind(azb, "#departRoute", all(depParts.toArray()));
                }
                // Gate LXZ supplies line-11 terminal return for all departures through this gate (never #dark!).
                if (entryHead != null) bind(entryHead, "#free11", read(azb, "@permit"));
                for (String qId : firstQs) bind(azb, "#entryHold", not(read(qId, "@SJ")));

                String axleId = p.station.axleCounter(gateId);
                var axleCh =
                        remoteKey.isEmpty()
                                ? ChannelKey.shared(dim, localKey, localKey + ":unlinked", "axle_count")
                                : ChannelKey.shared(dim, localKey, remoteKey, "axle_count");
                p.edits.externalBindings.put(
                        new Page(azb, "#axleHealthy").id(),
                        new ExternalBinding(axleCh, false, false, true, axleId));
                p.edits.externalBindings.put(
                        new Page(azb, "#axleClear").id(),
                        new ExternalBinding(axleCh, false, false, true, axleId));

                String[][] pairs = {
                    {"departReqOut", "@REQ", "peerDepartReq", "axle_depart_req"},
                    {"grantOut", "@GRANT", "peerGrantIn", "axle_depart_grant"},
                    {"busyOut", "@busy", "peerBusy", "axle_peer_busy"},
                    {"resetReqOut", "@RST_REQ", "peerResetReq", "axle_reset_req"},
                };
                for (var spec : pairs) {
                    var chOut =
                            remoteKey.isEmpty()
                                    ? ChannelKey.pendingDirected(dim, localKey, spec[3])
                                    : ChannelKey.directed(dim, localKey, remoteKey, spec[3]);
                    var chIn =
                            remoteKey.isEmpty()
                                    ? ChannelKey.pendingDirected(dim, localKey, spec[3] + "_in")
                                    : ChannelKey.directed(dim, remoteKey, localKey, spec[3]);
                    bind(azb, "#" + spec[0], read(azb, spec[1]));
                    p.edits.externalBindings.put(
                            new Page(azb, "#" + spec[0]).id(),
                            new ExternalBinding(chOut, true, false, true, ""));
                    p.edits.externalBindings.put(
                            new Page(azb, "#" + spec[2]).id(),
                            new ExternalBinding(chIn, false, true, true, ""));
                }
            }
        }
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
