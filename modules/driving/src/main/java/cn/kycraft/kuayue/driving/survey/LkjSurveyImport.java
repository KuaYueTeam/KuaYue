package cn.kycraft.kuayue.driving.survey;

import static cn.kycraft.kuayue.driving.data.LkjData.*;

import cn.kycraft.kuayue.driving.data.LkjData;
import cn.kycraft.kuayue.driving.data.LkjSurveyData;
import cn.kycraft.kuayue.driving.data.LkjSurveyRefresh;
import cn.kycraft.kuayue.driving.data.LkjProjectEdits;
import cn.kycraft.kuayue.interlocking.survey.*;
import cn.kycraft.kuayue.interlocking.survey.RailwaySnapshot.Part;

import net.minecraft.server.level.ServerPlayer;

import java.nio.charset.StandardCharsets;
import java.util.*;

/** Offline adapter over saved survey business snapshots. Never queries world track geometry. */
public final class LkjSurveyImport {
    private LkjSurveyImport() {}

    public record ImportOption(UUID id, UUID lineId, String lineName, LineDirection direction,
            UUID startStationId, String startStationName, UUID endStationId, String endStationName,
            String pathName, double length) {}


    record Candidate(ImportOption option, List<Part> parts) {}

    /** Collect the actual traversals while the resolved station and interval parts are available. */
    static final class Adoption {
        private final Map<UUID, LkjSurveyData.Drawing> drawings = new HashMap<>();
        private final List<LkjSurveyData.Path> paths = new ArrayList<>();

        Adoption(LkjSurveyData survey) {
            for (var drawing : survey.library()) drawings.put(drawing.id(), drawing);
        }

        void record(UUID routeId, Candidate chosen, List<Part> actual) {
            var sections = new ArrayList<LkjSurveyData.Section>();
            for (int i = 0; i < actual.size(); i++) {
                var selected = chosen.parts().get(i);
                var drawing = drawings.get(selected.sheetId());
                if (drawing == null) throw new IllegalArgumentException("找不到径路采用的原图 " + selected.document().name());
                sections.add(new LkjSurveyData.Section(drawing, selected.source().id(), actual.get(i).source().path()));
            }
            paths.add(new LkjSurveyData.Path(routeId, chosen.option().id(), sections));
        }

        LkjSurveyData finish(LkjSurveyData old, UUID normal) {
            return old.adopt(new LkjSurveyData.Snapshot(normal, paths));
        }
    }

    public static List<ImportOption> options(List<SurveyDocument> documents) {
        return candidates(documents).stream().map(Candidate::option).toList();
    }

    private static List<Candidate> candidates(List<SurveyDocument> documents) {
        return routes(SurveySnapshots.resolved(documents));
    }

    static List<Candidate> routes(List<Part> parts) {
        var result = new ArrayList<Candidate>();
        for (var part : parts)
            if (part.document().stationId() != null && part.source().sign() != 0)
                collect(parts, new ArrayList<>(List.of(part)), result);
        return List.copyOf(result);
    }

    private static void collect(List<Part> available, List<Part> chain, List<Candidate> result) {
        var first = chain.getFirst();
        var last = chain.getLast();
        if (chain.size() > 1 && last.document().stationId() != null
                && !last.document().stationId().equals(first.document().stationId())) {
            var stations = chain.stream().filter(p -> p.document().stationId() != null)
                    .map(p -> p.document().name()).toList();
            UUID lineId = first.source().service().line();
            String line = first.document().lines().stream().filter(l -> l.id().equals(lineId))
                    .map(RailwaySnapshot.Line::name).findFirst().orElse("未命名线路");
            String identity = chain.stream().map(p -> p.document().id() + "/" + p.source().id())
                    .collect(java.util.stream.Collectors.joining("/"));
            String via = chain.stream().filter(p -> p.document().stationId() != null)
                    .map(p -> p.document().name() + p.document().stocks().stream()
                            .filter(s -> s.hasUsablePath() && SurveyRails.overlaps(p.source().path(), s.path()))
                            .map(s -> " " + s.name() + "道")
                            .collect(java.util.stream.Collectors.joining()))
                    .collect(java.util.stream.Collectors.joining(" → "));
            result.add(new Candidate(new ImportOption(stable(identity), lineId, line,
                    first.source().sign() < 0 ? LineDirection.UP : LineDirection.DOWN,
                    first.document().stationId(), stations.getFirst(), last.document().stationId(),
                    stations.getLast(), via + intervalDescription(chain), chain.stream().mapToDouble(p -> StationSheet.length(p.source().path())).sum()),
                    List.copyOf(chain)));
            if (result.size() > 1024) throw new IllegalArgumentException("已保存路线候选过多，请先明确测绘走向");
        }
        for (var next : available) {
            if (chain.stream().anyMatch(p -> p.source().id().equals(next.source().id()))) continue;
            if (!connects(last, next)) continue;
            chain.add(next);
            collect(available, chain, result);
            chain.removeLast();
        }
    }

    static boolean connects(Part last, Part next) {
        // LKJ keeps separate mileage axes and switches at the common signal.
        return last.source().service().line().equals(next.source().service().line())
                && SurveySnapshots.connects(last, next);
    }

    static SurveyRails.Rail railFor(RailwaySnapshot.Area doc, SurveyRails.Leg leg) {
        double from = Math.min(leg.from(), leg.to());
        double to = Math.max(leg.from(), leg.to());
        return doc.map().rails.stream()
                .filter(r -> r.edge().equals(leg.edge()) && r.lo() <= from + 1e-6 && r.hi() >= to - 1e-6)
                .findFirst()
                .orElseThrow(() -> new IllegalArgumentException("测绘径路缺少轨段: " + leg.edge()));
    }

    private static String intervalDescription(List<Part> parts) {
        var intervals=parts.stream().filter(p -> p.document().stationId()==null).toList();
        if (intervals.isEmpty()) return "";
        var signals=intervals.stream().flatMap(p -> p.document().map().gates.stream()
                .filter(g -> !g.entry() && g.kind() != SurveyRails.SignalKind.SHUNT && !g.number().isBlank() && !SurveyRails.offsets(p.source().path(),g.point()).isEmpty())
                .map(SurveyRails.Gate::number)).distinct().toList();
        return " · " + (signals.isEmpty() ? "" : String.join("/",signals)+" · ")
                + String.format(java.util.Locale.ROOT,"%.1fm",intervals.stream().mapToDouble(p -> StationSheet.length(p.source().path())).sum());
    }

    /** Append distinct physical paths as a numbered pair. A shared bidirectional line needs only one number. */
    public static Project append(Project old, UUID upOption, UUID downOption, String name) {
        return importPair(old, upOption, downOption, name, null);
    }

    /** Regenerate only the selected journey pair from the reviewed project drawings. */
    public static Project refresh(Project old, UUID upOption, UUID downOption, UUID normalId) {
        return review(old, upOption, downOption, normalId).apply(List.of());
    }

    /** Compare with adopted drawings before replacing the journey or changing inbound choices. */
    public static LkjSurveyRefresh review(Project old, UUID upOption, UUID downOption, UUID normalId) {
        var normal = old.journey(normalId).filter(j -> !j.reverse()).orElseThrow(
                () -> new IllegalArgumentException("请重新选择正向交路"));
        return new LkjSurveyRefresh(old, importPair(old, upOption, downOption, normal.name(), normal), normalId);
    }

    private static Project importPair(Project old, UUID upOption, UUID downOption, String name,
            Journey existing) {
        return importPair(old, upOption, downOption, name, existing, candidates(old.survey().documents()));
    }

    static Project importPair(Project old, UUID upOption, UUID downOption, String name,
            Journey existing, List<Candidate> choices) {
        var up = choices.stream().filter(c -> c.option().id().equals(upOption)).findFirst()
                .orElseThrow(() -> new IllegalArgumentException("上行路线候选已失效"));
        var down = choices.stream().filter(c -> c.option().id().equals(downOption)).findFirst()
                .orElseThrow(() -> new IllegalArgumentException("下行路线候选已失效"));
        if (up.option().direction() != LineDirection.UP || down.option().direction() != LineDirection.DOWN
                || !up.option().startStationId().equals(down.option().endStationId())
                || !up.option().endStationId().equals(down.option().startStationId()))
            throw new IllegalArgumentException("请选择同一对起止站的上行及下行实际路线");
        var routes = new ArrayList<LkjData.Route>();
        var stations = new ArrayList<>(old.stations());
        var journeys = new ArrayList<>(old.journeys());
        boolean separate = !SurveySnapshots.sameLineReversed(up.parts(), down.parts());
        var pair = existing == null ? null : old.reverseOf(existing.id()).orElse(null);
        if (existing != null && separate != (pair != null))
            throw new IllegalArgumentException("单双线关系已改变，请另建交路");
        int number = existing == null ? LkjProjectEdits.nextNumber(old) : existing.number();
        String title = name.isBlank() ? down.option().startStationName() + "—" + down.option().endStationName() : name;
        UUID normal = existing == null ? UUID.randomUUID() : existing.id();
        var adoption = new Adoption(old.survey());
        var upPath = appendEntry(up, normal, number, routes, stations, null, existing, adoption);
        var downPath = appendEntry(down, normal, number, routes, stations, null, existing, adoption);
        if (existing == null) journeys.add(new Journey(normal, number, title, upPath.id(), downPath.id()));
        if (separate) {
            int reverseNumber = pair == null ? LkjProjectEdits.availableAfter(old, number) : pair.number();
            UUID reverse = pair == null ? UUID.randomUUID() : pair.id();
            var reverseUp = appendEntry(opposite(down), reverse, reverseNumber, routes, stations, downPath, pair, adoption);
            var reverseDown = appendEntry(opposite(up), reverse, reverseNumber, routes, stations, upPath, pair, adoption);
            if (pair == null) journeys.add(new Journey(reverse, reverseNumber, title, reverseUp.id(), reverseDown.id(), normal));
        }

        var result = new ArrayList<LkjData.Route>();
        if (existing == null) {
            result.addAll(old.routes());
            result.addAll(routes);
        } else {
            var fresh = new LinkedHashMap<UUID, LkjData.Route>();
            for (var route : routes) fresh.put(route.id(), route);
            for (var route : old.routes()) {
                if (normal.equals(route.journeyId()) || pair != null && pair.id().equals(route.journeyId())) {
                    var update = fresh.remove(route.id());
                    if (update == null) {
                        if (outsideSelection(old, route, routes)) continue;
                        throw new IllegalArgumentException("原股道径路已不存在，请核对测绘图或另建交路");
                    }
                    result.add(update);
                } else result.add(route);
            }
            result.addAll(fresh.values());
        }
        return new Project(old.id(), old.name(), old.outputDirectory(), stations, result, journeys,
                old.surveyEdits(), adoption.finish(old.survey(), normal));
    }

    // A shortened selection drops generated sidings of excluded stations. A lost siding at a
    // retained station, or a siding with its own compilation records, still requires review.
    private static boolean outsideSelection(Project old, LkjData.Route side, List<LkjData.Route> selected) {
        var mainId = old.journey(side.journeyId()).orElseThrow().routeId(side.lineDirection());
        var track = old.route(mainId).orElseThrow().tracks().stream()
                .filter(t -> side.id().equals(t.pathRouteId())).findFirst().orElse(null);
        if (track == null || selected.stream().filter(r -> r.id().equals(mainId))
                .flatMap(r -> r.stations().stream()).anyMatch(s -> s.stationId().equals(track.stationId())))
            return false;
        return old.surveyEdits().stream().noneMatch(e -> e.route().equals(side.id())
                        || e.route().equals(mainId) && track.id().equals(e.recordId()))
                && side.limits().isEmpty() && side.facilities().isEmpty() && side.corrections().isEmpty()
                && side.boundaries().isEmpty() && side.neutralSections().isEmpty() && side.combinations().isEmpty()
                && side.connections().stream().allMatch(c -> c.kind() == ChoiceKind.SIDING);
    }

    private static Candidate opposite(Candidate original) {
        var o = original.option();
        var option = new ImportOption(o.id(), o.lineId(), o.lineName(), o.direction().opposite(),
                o.endStationId(), o.endStationName(), o.startStationId(), o.startStationName(),
                o.endStationName() + " → " + o.startStationName() + " · " + o.lineName() + "反向", o.length());
        return new Candidate(option, original.parts().reversed().stream().map(SurveySnapshots::opposite).toList());
    }

    private static LkjData.Route appendEntry(Candidate chosen, UUID owner, int number,
            List<LkjData.Route> routes, List<Station> stations, LkjData.Route normal, Journey existing,
            Adoption adoption) {
        UUID id = existing == null ? UUID.randomUUID() : existing.routeId(chosen.option().direction());
        if (id == null) throw new IllegalArgumentException("该方向没有原径路，请另建交路");
        var route = compose(chosen, owner, number, id);
        if (normal != null) {
            // Mirror the measured segments, not just the km at one end. Across a mileage
            // break the upstream side and downstream side can have different readings.
            var mileage = new ArrayList<Mileage>();
            for (var m : normal.mileage().reversed())
                mileage.add(new Mileage(normal.length() - m.to(), normal.length() - m.from(),
                        m.kilometreAtFrom() + m.sign() * (m.to() - m.from()) / 1000, -m.sign()));
            route = route.withMileage(mileage);
        }
        adoption.record(id, chosen, chosen.parts());
        var withStocks = LkjStockImport.attach(chosen, route, owner, number, adoption);
        routes.addAll(withStocks);
        for (var part : chosen.parts()) {
            var doc = part.document();
            if (doc.stationId() != null && stations.stream().noneMatch(s -> s.id().equals(doc.stationId())))
                stations.add(new Station(doc.stationId(), stations.stream().mapToInt(Station::number)
                        .max().orElse(0) + 1, doc.name()));
        }
        return withStocks.getFirst();
    }

    static LkjData.Route compose(Candidate chosen, UUID journeyId, int number) {
        return compose(chosen, journeyId, number, UUID.randomUUID());
    }

    static LkjData.Route compose(Candidate chosen, UUID journeyId, int number, UUID routeId) {
        var documents = chosen.parts().stream().map(Part::document).distinct().toList();
        var selected = chosen.parts().stream().map(p -> p.source().id()).collect(java.util.stream.Collectors.toSet());
        var fragments = extractRailway(Project.empty("导入快照"), documents, selected);
        var ordered = chosen.parts().stream().map(p -> fragments.routes().stream()
                .filter(r -> r.id().equals(p.source().id())).findFirst().orElseThrow().number()).toList();
        var merged = join(fragments, documents, ordered, chosen.option().pathName()).routes().getLast();
        var option = chosen.option();
        return new LkjData.Route(routeId, number, option.pathName(), merged.length(), merged.direction(),
                option.startStationId(), option.endStationId(), merged.mileage(), merged.grades(), merged.limits(),
                merged.signals(), merged.stations(), merged.boundaries(), merged.neutralSections(), merged.curves(),
                merged.facilities(), merged.corrections(), merged.connections(), journeyId,
                option.direction(), option.lineId(), option.lineName(), List.of());
    }

    private static Signal alignmentExitSignal(List<Signal> signals, double centreAt) {
        var exits =
                signals.stream()
                        .filter(
                                s ->
                                        s.kind() == SignalKind.EXIT
                                                && s.direction() == Direction.FORWARD)
                        .toList();
        if (exits.isEmpty()) return null;
        if (exits.size() == 1) return exits.getFirst();
        return exits.stream()
                .filter(s -> s.at() >= centreAt - 1e-6)
                .min(Comparator.comparingDouble(Signal::at))
                .orElseGet(exits::getLast);
    }

    static UUID signalId(RailwaySnapshot.Area doc, SurveyRails.Gate gate) {
        return stable("lkj/signal/" + equipment(doc, gate));
    }

    private static UUID equipment(RailwaySnapshot.Area doc, SurveyRails.Gate gate) {
        if (gate.division())
            return stable(
                    doc.dimension()
                            + "/division/"
                            + gate.point().key()
                            + "/"
                            + gate.forward());
        if (gate.id() == null)
            return stable(
                    doc.id()
                            + "/signal/"
                            + gate.point().edge()
                            + "/"
                            + gate.point().at()
                            + "/"
                            + gate.forward());
        return gate.id();
    }

    static Project extract(Project old, List<SurveyDocument> documents, Set<UUID> selected) {
        return extractRailway(old, SurveySnapshots.capture(documents).areas(), selected);
    }

    public static Project extractRailway(Project old, List<RailwaySnapshot.Area> documents, Set<UUID> selected) {
        var stations = new LinkedHashMap<UUID, Station>();
        var routes = new ArrayList<LkjData.Route>();
        for (var doc : documents) {
            if (doc.stationId() != null && doc.routes().stream().anyMatch(r -> selected.contains(r.id())))
                stations.computeIfAbsent(
                        doc.stationId(), id -> new Station(id, stations.size() + 1, doc.name()));
            for (var source : doc.routes()) {
                if (source.path().isEmpty() || !selected.contains(source.id())) continue;
                var grades = new ArrayList<Grade>();
                var curves = new ArrayList<Curve>();
                var signals = new ArrayList<Signal>();
                var miles = new ArrayList<Mileage>();
                var centres = new ArrayList<StationPoint>();
                double length = StationSheet.length(source.path()), cursor = 0;
                net.minecraft.world.phys.Vec3 last = null;
                for (var leg : source.path()) {
                    var rail = railFor(doc, leg);
                    var from = rail.xyz(leg.from());
                    if (last != null && last.distanceTo(from) > 0.05)
                        throw new IllegalArgumentException("测绘径路不连续: " + source.id());
                    // Existing sampled shape is a piecewise representation, not an assumed circular
                    // arc.
                    var cuts = new TreeSet<Double>();
                    cuts.add(0d);
                    cuts.add(leg.length());
                    for (int i = 1; i < rail.shape().size() - 1; i++) {
                        double at =
                                rail.lo()
                                        + (rail.hi() - rail.lo()) * i / (rail.shape().size() - 1d);
                        if (at > Math.min(leg.from(), leg.to())
                                && at < Math.max(leg.from(), leg.to()))
                            cuts.add(Math.abs(at - leg.from()));
                    }
                    var points = new ArrayList<>(cuts);
                    for (int i = 1; i < points.size(); i++) {
                        double a = points.get(i - 1), b = points.get(i);
                        var pa = rail.xyz(leg.from() + Math.signum(leg.to() - leg.from()) * a);
                        var pb = rail.xyz(leg.from() + Math.signum(leg.to() - leg.from()) * b);
                        double horizontal = Math.hypot(pb.x - pa.x, pb.z - pa.z);
                        double grade =
                                horizontal > 1e-9 ? (pb.y - pa.y) / horizontal * 1000 : Double.NaN;
                        grades.add(new Grade(cursor + a, cursor + b, grade));
                    }
                    for (int i = 1; i < points.size() - 1; i++) {
                        double a = points.get(i - 1), b = points.get(i), c = points.get(i + 1);
                        double sign = Math.signum(leg.to() - leg.from());
                        var pa = rail.xyz(leg.from() + sign * a);
                        var pb = rail.xyz(leg.from() + sign * b);
                        var pc = rail.xyz(leg.from() + sign * c);
                        double cross =
                                (pb.x - pa.x) * (pc.z - pa.z) - (pb.z - pa.z) * (pc.x - pa.x);
                        if (Math.abs(cross) > 1e-8) {
                            double ab = Math.hypot(pb.x - pa.x, pb.z - pa.z),
                                    bc = Math.hypot(pc.x - pb.x, pc.z - pb.z),
                                    ac = Math.hypot(pc.x - pa.x, pc.z - pa.z);
                            double radius = ab * bc * ac / (2 * Math.abs(cross));
                            curves.add(
                                    new Curve(
                                            stable(source.id() + "/curve/" + cursor + "/" + i),
                                            cursor + (a + b) / 2,
                                            cursor + (b + c) / 2,
                                            radius,
                                            cross < 0));
                        }
                    }
                    for (var gate : doc.map().gates)
                        if (gate.kind() != SurveyRails.SignalKind.SHUNT && leg.contains(gate.point())) {
                            double at = cursor + Math.abs(gate.point().at() - leg.from());
                            Direction direction =
                                    gate.forward() == (leg.to() > leg.from())
                                            ? Direction.FORWARD
                                            : Direction.REVERSE;
                            // Both fragments may have been surveyed on opposite sides of a TEP
                            // replacement.
                            UUID id = signalId(doc, gate);
                            if (signals.stream().noneMatch(s -> s.id().equals(id)))
                                signals.add(
                                        new Signal(
                                                id,
                                                gate.number(),
                                                SignalKind.valueOf(gate.kind().name()),
                                                direction,
                                                at,
                                                gate.kind() == SurveyRails.SignalKind.BLOCK ? null : doc.stationId(),
                                                equipment(doc, gate)));
                        }
                    cursor += leg.length();
                    last = rail.xyz(leg.to());
                }
                // The last sampled slope ends at the same canonical path endpoint as this route.
                // Incremental sums and the stream-computed length can differ by a few ULPs.
                if (!grades.isEmpty()) {
                    var terminal = grades.getLast();
                    grades.set(grades.size() - 1, new Grade(terminal.from(), length, terminal.perMille()));
                }
                var scale = source.mileage();
                var cuts = new TreeSet<>(mileageBreaks(source));
                cuts.add(0d);
                cuts.add(length);
                double at = 0;
                for (double cut : cuts) {
                    // Stream length and incremental leg sums can differ by a few ULPs.
                    // Use the existing geometry tolerance, keeping the actual route endpoint.
                    double end = Math.abs(cut - length) < 1e-6 ? length : cut;
                    if (end - at <= 1e-6) continue;
                    if (end > at) {
                        var reading = scale.at(at);
                        var midpoint = scale.at((at + end) / 2);
                        if (reading.after() != null && midpoint.after() != null)
                            miles.add(
                                    new Mileage(
                                            at,
                                            end,
                                            reading.after() / 1_000_000d,
                                            midpoint.after() < reading.after() ? -1 : 1));
                    }
                    at = end;
                }
                for (var centre : source.centres())
                    if (!centre.pending() && doc.stationId() != null) {
                        var offsets = SurveyRails.offsets(source.path(), centre.point());
                        if (offsets.size() == 1) {
                            double centreAt = offsets.getFirst();
                            var alignSignal = alignmentExitSignal(signals, centreAt);
                            centres.add(
                                    new StationPoint(
                                            doc.stationId(),
                                            centreAt,
                                            alignSignal == null ? centreAt : alignSignal.at(),
                                            alignSignal == null ? null : alignSignal.id()));
                        }
                    }
                String line =
                        doc.lines().stream()
                                .filter(l -> l.id().equals(source.service().line()))
                                .map(RailwaySnapshot.Line::name)
                                .findFirst()
                                .orElse(doc.name());
                routes.add(
                        new LkjData.Route(
                                source.id(),
                                routes.size() + 1,
                                line
                                        + " · "
                                        + source.title()
                                        + " #"
                                        + (source.service().pass() + 1),
                                length,
                                Direction.FORWARD,
                                null,
                                null,
                                miles,
                                grades,
                                List.of(),
                                signals,
                                centres,
                                List.of(),
                                List.of(),
                                representativeCurves(curves),
                                List.of(),
                                List.of(),
                                List.of()));
            }
        }
        if (routes.isEmpty()) throw new IllegalArgumentException("测绘文件没有已明确采用的径路，请先在制图中选定走向");
        return new Project(
                old.id(),
                old.name(),
                old.outputDirectory(),
                List.copyOf(stations.values()),
                routes,
                Set.of());
    }

    /**
     * Ground-data preparation: reduce local curvature samples to one record per continuous
     * same-hand bend before saving the editable project. Display and runtime use these records as
     * supplied; manually entered radii are not aggregated again.
     */
    static List<Curve> representativeCurves(List<Curve> samples) {
        var ordered = samples.stream().sorted(Comparator.comparingDouble(Curve::from)).toList();
        var result = new ArrayList<Curve>();
        int start = 0;
        for (int end = 1; end <= ordered.size(); end++) {
            var last = ordered.get(end - 1);
            if (end < ordered.size()) {
                var next = ordered.get(end);
                if (last.to() == next.from() && last.right() == next.right()) continue;
            }
            var bend = ordered.subList(start, end);
            var byRadius = bend.stream().sorted(Comparator.comparingDouble(Curve::radius)).toList();
            double threshold = bend.stream().mapToDouble(c -> c.to() - c.from()).sum() * 0.8;
            double covered = 0, radius = byRadius.getLast().radius();
            for (var sample : byRadius) {
                covered += sample.to() - sample.from();
                if (covered >= threshold) {
                    radius = sample.radius();
                    break;
                }
            }
            var first = ordered.get(start);
            result.add(new Curve(first.id(), first.from(), last.to(), radius, first.right()));
            start = end;
        }
        return List.copyOf(result);
    }

    /** Explicitly ordered saved paths; no shortest-path or live-switch choice is made here. */
    private static Project join(
            Project project, List<RailwaySnapshot.Area> documents, List<Integer> numbers, String name) {
        if (numbers.isEmpty() || new HashSet<>(numbers).size() != numbers.size())
            throw new IllegalArgumentException("请顺序选择至少两段不同的测绘交路");
        var chosen = new ArrayList<LkjData.Route>();
        SurveyRails.Point last = null;
        for (int number : numbers) {
            var route =
                    project.routes().stream()
                            .filter(r -> r.number() == number)
                            .findFirst()
                            .orElseThrow(() -> new IllegalArgumentException("交路号不存在: " + number));
            if (route.direction() != Direction.FORWARD || !route.connections().isEmpty())
                throw new IllegalArgumentException("请先按已选测绘走向拼接，再编制反向或分支连接");
            var source =
                    documents.stream()
                            .flatMap(d -> d.routes().stream())
                            .filter(r -> r.id().equals(route.id()))
                            .findFirst()
                            .orElseThrow(
                                    () ->
                                            new IllegalArgumentException(
                                                    "交路不是当前测绘文件中的原始走向: " + number));
            if (source.path().isEmpty() || source.startPoint() == null || source.endPoint() == null)
                throw new IllegalArgumentException("测绘走向缺少明确端点: " + number);
            if (Math.abs(StationSheet.length(source.path()) - route.length()) > 1e-6)
                throw new IllegalArgumentException("交路长度已经修改，不能沿用测绘连接: " + number);
            if (last != null && last.xyz().distanceTo(source.startPoint().xyz()) > 0.05)
                throw new IllegalArgumentException("所选测绘走向不连续，不能跨缺口拼接: " + number);
            last = source.endPoint();
            chosen.add(route);
        }
        var mileage = new ArrayList<Mileage>();
        var explicitMileageBreaks = new TreeSet<Double>();
        var grades = new ArrayList<Grade>();
        var limits = new ArrayList<SpeedLimit>();
        var signals = new ArrayList<Signal>();
        var stations = new ArrayList<StationPoint>();
        var boundaries = new ArrayList<Boundary>();
        var neutral = new ArrayList<NeutralSection>();
        var curves = new ArrayList<Curve>();
        var facilities = new ArrayList<Facility>();
        var corrections = new ArrayList<Correction>();
        record Span(double start, double end, int sign) {}
        var spans = new ArrayList<Span>();
        double length = 0;
        Double boundaryCalibration = null;
        UUID previousLine = null;
        for (var route : chosen) {
            final double offset = length;
            var source = documents.stream().flatMap(d -> d.routes().stream())
                    .filter(r -> r.id().equals(route.id())).findFirst().orElseThrow();
            spans.add(new Span(offset, offset + route.length(), source.sign()));
            mileageBreaks(source).forEach(at -> explicitMileageBreaks.add(offset + at));
            double firstMapped = route.mileage().isEmpty() ? route.length() : route.mileage().getFirst().from();
            boolean sameLine = source.service().line().equals(previousLine);
            previousLine = source.service().line();
            if (sameLine && firstMapped > 0 && (boundaryCalibration != null || !mileage.isEmpty())) {
                var prior = mileage.isEmpty() ? null : mileage.getLast();
                if (boundaryCalibration != null || Math.abs(prior.to() - offset) < 1e-6) {
                    double kilometre = boundaryCalibration != null ? boundaryCalibration
                            : prior.kilometreAtFrom() + (prior.to() - prior.from()) * prior.sign() / 1000;
                    mileage.add(new Mileage(offset, offset + firstMapped, kilometre, source.sign()));
                }
            }
            route.mileage()
                    .forEach(
                            v ->
                                    mileage.add(
                                            new Mileage(
                                                    v.from() + offset,
                                                    v.to() + offset,
                                                    v.kilometreAtFrom(),
                                                    v.sign())));
            route.grades()
                    .forEach(
                            v ->
                                    grades.add(
                                            new Grade(
                                                    v.from() + offset,
                                                    v.to() + offset,
                                                    v.perMille())));
            route.limits()
                    .forEach(
                            v ->
                                    limits.add(
                                            new SpeedLimit(
                                                    v.from() + offset, v.to() + offset, v.kmh())));
            for (var v : route.signals()) {
                var existing = signals.stream().filter(s -> s.id().equals(v.id())).findFirst();
                if (existing.isPresent()) {
                    if (Math.abs(existing.get().at() - (v.at() + offset)) > 1e-6)
                        throw new IllegalArgumentException("同一信号机被重复经过，请在测绘中拆分走向: " + v.number());
                    var previous = existing.get();
                    if (previous.stationId() != null && v.stationId() != null
                            && !previous.stationId().equals(v.stationId()))
                        throw new IllegalArgumentException("同一信号机的所属站冲突: " + v.number());
                    // An interval snapshot knows the boundary signal identity but not its station.
                    // Keep the explicit station assignment when its station sheet is encountered.
                    if (previous.stationId() == null && v.stationId() != null)
                        signals.set(signals.indexOf(previous), new Signal(previous.id(), previous.number(),
                                previous.kind(), previous.direction(), previous.at(), v.stationId(),
                                previous.sourceSignalId(), previous.huAdvance()));
                } else
                    signals.add(
                            new Signal(
                                    v.id(),
                                    v.number(),
                                    v.kind(),
                                    v.direction(),
                                    v.at() + offset,
                                    v.stationId(), v.sourceSignalId(), v.huAdvance()));
            }
            route.stations()
                    .forEach(
                            v ->
                                    stations.add(
                                            new StationPoint(
                                                    v.stationId(),
                                                    v.at() + offset,
                                                    v.alignmentAt() + offset, v.alignmentSignalId())));
            route.boundaries()
                    .forEach(
                            v ->
                                    boundaries.add(
                                            new Boundary(
                                                    v.id(),
                                                    v.stationId(),
                                                    v.direction(),
                                                    v.at() + offset)));
            route.neutralSections()
                    .forEach(
                            v ->
                                    neutral.add(
                                            new NeutralSection(
                                                    v.id(),
                                                    v.direction(),
                                                    v.from() == null ? null : v.from() + offset,
                                                    v.to() == null ? null : v.to() + offset,
                                                    v.markers().stream()
                                                            .map(at -> at + offset)
                                                            .toList())));
            route.curves()
                    .forEach(
                            v ->
                                    curves.add(
                                            new Curve(
                                                    v.id(),
                                                    v.from() + offset,
                                                    v.to() + offset,
                                                    v.radius(),
                                                    v.right())));
            route.facilities()
                    .forEach(
                            v ->
                                    facilities.add(
                                            new Facility(
                                                    v.id(),
                                                    v.kind(),
                                                    v.name(),
                                                    v.from() + offset,
                                                    v.to() + offset)));
            route.corrections()
                    .forEach(
                            v ->
                                    corrections.add(
                                            new Correction(
                                                    v.id(),
                                                    v.signalId(),
                                                    v.at() + offset,
                                                    v.direction(),
                                                    v.automatic())));
            // A calibration exactly at a paper's end governs the next paper, without a zero-length
            // record.
            boundaryCalibration = null;
            if (mileageBreaks(source).stream().anyMatch(at -> Math.abs(at - route.length()) < 1e-6)) {
                var reading = source.mileage().at(route.length()).after();
                if (reading != null) boundaryCalibration = reading / 1_000_000d;
            }
            length += route.length();
        }
        if (!mileage.isEmpty() && mileage.getFirst().from() > 1e-6) {
            double cursor = mileage.getFirst().from();
            double km = mileage.getFirst().kilometreAtFrom();
            var prefix = new ArrayList<Mileage>();
            for (int i = spans.size() - 1; i >= 0 && cursor > 1e-6; i--) {
                var span = spans.get(i);
                if (span.start() >= cursor - 1e-6) continue;
                double hi = Math.min(cursor, span.end());
                double lo = span.start();
                km -= (hi - lo) * span.sign() / 1000d;
                prefix.add(new Mileage(lo, hi, km, span.sign()));
                cursor = lo;
            }
            Collections.reverse(prefix);
            mileage.addAll(0, prefix);
        }
        var routes = new ArrayList<>(project.routes());
        routes.add(
                new LkjData.Route(
                        UUID.randomUUID(),
                        routes.stream().mapToInt(LkjData.Route::number).max().orElse(0) + 1,
                        name,
                        length,
                        Direction.FORWARD,
                        null,
                        null,
                        compactMileage(mileage, explicitMileageBreaks),
                        grades,
                        limits,
                        signals,
                        stations,
                        boundaries,
                        neutral,
                        curves,
                        facilities,
                        corrections,
                        List.of()));
        return new Project(
                project.id(),
                project.name(),
                project.outputDirectory(),
                project.stations(),
                routes,
                project.journeys(), project.surveyEdits(), project.survey());
    }

    /** Only calibration, reference and physical reversal points change the mileage mapping. */
    private static Set<Double> mileageBreaks(RailwaySnapshot.Route source) {
        return source.mileageBreaks();
    }

    /**
     * A paper seam alone is not a calibration. Explicit equal-value recalibrations remain visible.
     */
    private static List<Mileage> compactMileage(List<Mileage> segments, Set<Double> explicitBreaks) {
        var result = new ArrayList<Mileage>();
        for (var next : segments) {
            var previous = result.isEmpty() ? null : result.getLast();
            boolean explicit = explicitBreaks.stream().anyMatch(at -> Math.abs(at - next.from()) < 1e-6);
            if (previous != null && !explicit && previous.sign() == next.sign()
                    && Math.abs(previous.to() - next.from()) < 1e-6
                    && Math.abs(previous.kilometreAtFrom() + (previous.to() - previous.from()) * previous.sign() / 1000
                            - next.kilometreAtFrom()) < 1e-9)
                result.set(result.size() - 1, new Mileage(previous.from(), next.to(), previous.kilometreAtFrom(), previous.sign()));
            else result.add(next);
        }
        return List.copyOf(result);
    }

    private static UUID stable(String text) {
        return UUID.nameUUIDFromBytes(text.getBytes(StandardCharsets.UTF_8));
    }
}
