package cn.kycraft.kuayue.interlocking.survey;

import static cn.kycraft.kuayue.interlocking.survey.StationSheet.*;
import static cn.kycraft.kuayue.interlocking.survey.SurveyDocument.*;

import java.util.*;
import java.util.function.*;

/** Build and validate an independent candidate; neither input document is ever modified. */
final class SheetMerge {
    static StationSheet merge(StationSheet base, StationSheet incoming, boolean geometry) {
        if (!base.measured()
                || !incoming.measured()
                || !base.document.dimension.equals(incoming.document.dimension))
            throw new IllegalArgumentException("请放入同维度的实测图纸");
        var result = new StationSheet(base.document);
        if (geometry) {
            result.document.map = union(base.map(), incoming.map());
            addSeed(result.document, incoming.document.seed);
            incoming.document.extensions.forEach(seed -> addSeed(result.document, seed));
        }
        String mismatch = mismatch(base, incoming);
        if (!geometry && !mismatch.isEmpty()) throw new IllegalArgumentException(mismatch);
        boolean mileageOnly = !mismatch.isEmpty();
        boolean sameStation = !mileageOnly && base.isStation() && incoming.isStation();
        if (!mileageOnly && result.isStation()) result.document.name = incoming.document.name;
        var mapped = new StationSheet(incoming.document);
        var target = result.map();
        mapped.revalidate(target);
        result.revalidate(target, base.map());
        if (!mileageOnly)
            combine(result.document.centres, mapped.document.centres,
                    (a, b) -> Objects.equals(a.id, b.id) || PaperNetwork.matches(a, b), Located::copy);
        var visitIds = new HashMap<UUID, UUID>();
        for (var source : mapped.document.routes)
            for (var dest : result.document.routes)
                if (dest.service.equals(source.service)
                        && (sameSection(dest, source) || sameStation && dest.sign() != 0
                                && dest.sign() == source.sign())) {
                    if (sameStation && !sameSection(dest, source)
                            && dest.adopted != null && source.adopted != null)
                        throw new IllegalArgumentException("同一线路、行别和经过次数对应不同正线，请核对经过次数");
                    visitIds.put(source.id, dest.id);
                }
        var stockIds = new HashMap<UUID, UUID>();
        if (!mileageOnly)
            for (var stock : mapped.document.stocks)
                for (var local : result.document.stocks)
                    if (local.id.equals(stock.id) || local.name.equals(stock.name)
                            && !local.pending && !stock.pending && !stock.path.isEmpty()
                            && SurveyRails.samePath(target, local.path, target, stock.path))
                        stockIds.put(stock.id, local.id);
        for (var line : mapped.document.lines) {
            var local =
                    result.document.lines.stream()
                            .filter(l -> l.id().equals(line.id()))
                            .findFirst();
            if (local.isPresent())
                result.document.lines.set(result.document.lines.indexOf(local.get()), line);
            else result.document.lines.add(line);
        }
        if (!mileageOnly)
            for (var stock : mapped.document.stocks) {
                var other = stock.copy();
                other.id = stockIds.getOrDefault(other.id, other.id);
                var local =
                        result.document.stocks.stream()
                                .filter(t -> t.id.equals(other.id))
                                .findFirst()
                                .orElse(null);
                if (local == null) result.document.stocks.add(other);
                else {
                    if (!local.equals(other)) StockEdits.invalidateRoutes(result, local.id);
                    result.document.stocks.set(result.document.stocks.indexOf(local), other);
                }
            }
        for (var source : mapped.document.routes) {
            var other = source.copy();
            for (var pin : other.via())
                if (pin.stock != null) pin.stock = stockIds.getOrDefault(pin.stock, pin.stock);
            if (mileageOnly) {
                if (other.mileage.isEmpty()) continue;
                other.declarations.clear();
                other.references.clear();
                if (other.via().stream().anyMatch(p -> p.stock != null)) {
                    var via = new ArrayList<Waypoint>();
                    SurveyRails.Leg previous = null;
                    for (var leg : pathOf(other)) {
                        if (previous != null
                                && previous.edge().equals(leg.edge())
                                && !SurveyRails.sameDirection(previous, leg)) {
                            var reverse = new Waypoint(target.pointAt(leg.edge(), leg.from()));
                            reverse.reverse = true;
                            via.add(reverse);
                        }
                        via.add(
                                new Waypoint(
                                        target.pointAt(leg.edge(), (leg.from() + leg.to()) / 2)));
                        previous = leg;
                    }
                    other.adopted.via.clear();
                    other.adopted.via.addAll(via);
                }
            }
            RouteEdits.cancelPreview(other);
            for (var reference : other.references)
                if (reference.source != null)
                    reference.source.visit =
                            visitIds.getOrDefault(reference.source.visit, reference.source.visit);
            if (incoming.isStation() && !mileageOnly)
                for (var d : other.declarations)
                    if (Objects.equals(d.station, incoming.document.station))
                        d.station = result.document.station;
            var local =
                    result.document.routes.stream()
                            .filter(p -> p.service.equals(other.service))
                            .filter(p -> sameSection(p, other))
                            .findFirst()
                            .orElse(null);
            if (local == null) {
                result.document.routes.add(other);
                continue;
            }
            combine(
                    local.mileage,
                    other.mileage,
                    (a, b) -> Objects.equals(a.id, b.id) || PaperNetwork.matches(a, b),
                    MileageMark::copy);
            combine(
                    local.references,
                    other.references,
                    (a, b) -> Objects.equals(a.id, b.id),
                    MileageReference::copy);
            combine(
                    local.declarations,
                    other.declarations,
                    (a, b) -> Objects.equals(a.id, b.id) || PaperNetwork.matches(a.local, b.local),
                    Declaration::copy);
            if (!mileageOnly) RouteEdits.replace(local, other);
        }
        if (result.document.lines.size() == 1 && result.document.selection.line == null)
            result.activate(result.document.lines.getFirst().id());
        result.revalidate(result.map());
        for (var r : result.document.routes) {
            var resultMileage = RouteMileage.resolve(r, result.map());
            if (resultMileage.conflict())
                throw new IllegalArgumentException(result.document.name() + " · " + r.title()
                        + " · " + resultMileage.problem());
        }
        var conflicts = SurveyMainlines.conflicts(result.document, Route::sign);
        if (!conflicts.isEmpty()) throw new IllegalArgumentException(conflicts.values().iterator().next());
        return result;
    }

    private static void addSeed(SurveyDocument target, SurveyRails.Point point) {
        if (point == null || point.equals(target.seed)) return;
        if (target.seed == null) target.seed = point;
        else if (!target.extensions.contains(point)) target.extensions.add(point);
    }

    /** Appending a survey has no incoming annotations. Preserve the identity and edits of the first drawing. */
    static StationSheet append(SurveyDocument original, SurveyRails captured, SurveyRails.Point seed, String dimension) {
        if (original.map == null || original.map.rails.isEmpty())
            throw new IllegalArgumentException("请先测绘第一处钢轨");
        if (!original.dimension.equals(dimension)) throw new IllegalArgumentException("请在原图所在维度扩展范围");
        if (captured.rails.isEmpty()) throw new IllegalArgumentException("此处没有可测钢轨");
        if (captured.rails.stream().allMatch(r -> covered(r, original.map.rails)))
            throw new IllegalArgumentException("这段钢轨已在图内");
        var out = new StationSheet(original);
        var map = SurveySignalNumbers.initialise(original.map, union(original.map, captured));
        out.document.map = map;
        addSeed(out.document, seed);
        // Disjoint additions cannot invalidate an existing route. Recheck only when the
        // original survey has actually been resegmented or replaced.
        if (!new HashSet<>(map.rails).containsAll(original.map.rails))
            out.revalidate(map, original.map);
        return out;
    }

    static String mismatch(StationSheet base, StationSheet incoming) {
        if (!base.isStation() && !incoming.isStation()) return "";
        if (!base.isStation()
                || !incoming.isStation()
                || !STATION_CODE.matcher(base.code()).matches()
                || !STATION_CODE.matcher(incoming.code()).matches()) return "车站缺少车站码，未迁移车站标注";
        return base.code().equals(incoming.code()) ? "" : "车站码不同，未迁移车站标注";
    }

    private static boolean sameSection(Route a, Route b) {
        return a.id.equals(b.id)
                || RouteSection.of(a)
                        .flatMap(left -> RouteSection.of(b).map(left::matches))
                        .orElse(false);
    }

    private static <T> void combine(
            List<T> local, List<T> incoming, BiPredicate<T, T> same, Function<T, T> copy) {
        for (var mark : incoming) {
            local.removeIf(t -> same.test(t, mark));
            local.add(copy.apply(mark));
        }
    }

    static SurveyRails union(SurveyRails a, SurveyRails b) {
        var replaced = new HashSet<SurveyRails.Rail>();
        for (var rail : a.rails) if (covered(rail, b.rails)) replaced.add(rail);
        validateSubdivision(a, b, replaced);
        var edges = new TreeMap<String, List<SurveyRails.Rail>>();
        // Copies of a drawing may share the same immutable map. Source role is not object identity.
        for (var rail : b.rails)
            edges.computeIfAbsent(rail.edge(), k -> new ArrayList<>()).add(rail);
        for (var rail : a.rails) {
            // A rebuilt Create graph can cover the same rail with different edge IDs.
            if (replaced.contains(rail)) continue;
            edges.computeIfAbsent(rail.edge(), k -> new ArrayList<>()).add(rail);
        }
        var result = new ArrayList<SurveyRails.Rail>();
        for (var runs : edges.values()) {
            var rawCuts = new TreeSet<Double>();
            runs.forEach(
                    r -> {
                        rawCuts.add(r.lo());
                        rawCuts.add(r.hi());
                    });
            var cuts = new ArrayList<Double>();
            for (double c : rawCuts) {
                if (cuts.isEmpty() || c - cuts.getLast() > SurveyRails.EPS) cuts.add(c);
            }
            if (cuts.size() < 2) continue;
            for (int idx = 0; idx + 1 < cuts.size(); idx++) {
                double begin = cuts.get(idx);
                double hi = cuts.get(idx + 1);
                if (hi - begin <= SurveyRails.EPS) continue;
                var source =
                        runs.stream()
                                .filter(
                                        r ->
                                                r.lo() <= begin + SurveyRails.EPS
                                                        && r.hi() >= hi - SurveyRails.EPS)
                                .findFirst();
                if (source.isEmpty()) continue;
                var r = source.get();
                if (begin == r.lo() && hi == r.hi()) {
                    result.add(r);
                    continue;
                }
                int n =
                        Math.max(
                                1,
                                (int)
                                        Math.ceil(
                                                (hi - begin)
                                                        / (r.hi() - r.lo())
                                                        * (r.shape().size() - 1)));
                var shape = new ArrayList<net.minecraft.world.phys.Vec3>();
                for (int j = 0; j <= n; j++) shape.add(r.xyz(begin + (hi - begin) * j / n));
                result.add(
                        new SurveyRails.Rail(
                                r.edge(),
                                r.vertex(begin),
                                r.vertex(hi),
                                begin,
                                hi,
                                shape,
                                r.source()));
            }
        }
        var gates = new LinkedHashSet<>(b.gates);
        var updated =
                b.gates.stream()
                        .map(g -> g.point().key() + "/" + g.forward())
                        .collect(java.util.stream.Collectors.toSet());
        var turns = new HashSet<>(a.turns);
        turns.addAll(b.turns);
        var combined = new SurveyRails(result, List.copyOf(gates), turns);
        for (var gate : a.gates) {
            if (updated.contains(gate.point().key() + "/" + gate.forward())) continue;
            var point = combined.rebind(gate.point(), a.tangent(gate.point()));
            if (point != null)
                gates.add(
                        new SurveyRails.Gate(
                                point,
                                gate.forward(),
                                gate.kind(),
                                gate.id(),
                                gate.number(),
                                gate.configuration(),
                                gate.terminal()));
        }
        var joints = new LinkedHashMap<UUID, SurveyRails.Insulator>();
        var occupiedJoints = new HashSet<String>();
        for (var joint : b.insulators) {
            joints.put(joint.id(), joint);
            occupiedJoints.add(joint.point().key());
        }
        for (var joint : a.insulators) {
            if (joints.containsKey(joint.id()) || occupiedJoints.contains(joint.point().key()))
                continue;
            var point = combined.rebind(joint.point(), a.tangent(joint.point()));
            if (point != null) joints.put(joint.id(), new SurveyRails.Insulator(point, joint.id()));
        }
        var forks = new TreeMap<>(a.forks);
        forks.putAll(b.forks);
        forks.keySet()
                .removeIf(k -> result.stream().noneMatch(r -> k.equals(r.a()) || k.equals(r.b())));
        var divisions = new ArrayList<>(b.divisions);
        for (var cut : a.divisions) {
            if (b.rail(cut) != null && !b.boundaryAt(cut)) continue;
            var point = combined.rebind(cut, a.tangent(cut));
            if (point != null) divisions.add(point);
        }
        var axles = new LinkedHashMap<UUID, SurveyRails.AxlePoint>();
        var occupiedAxles = new HashSet<String>();
        for (var axle : b.axleCounters) {
            axles.put(axle.id(), axle);
            occupiedAxles.add(axle.point().key());
        }
        for (var axle : a.axleCounters) {
            if (axles.containsKey(axle.id()) || occupiedAxles.contains(axle.point().key())) continue;
            var point = combined.rebind(axle.point(), a.tangent(axle.point()));
            if (point != null)
                axles.put(
                        axle.id(),
                        new SurveyRails.AxlePoint(point, axle.forward(), axle.id()));
        }
        return new SurveyRails(
                result,
                List.copyOf(gates),
                List.copyOf(joints.values()),
                turns,
                forks,
                divisions,
                List.copyOf(axles.values()));
    }

    private static void validateSubdivision(
            SurveyRails old, SurveyRails incoming, Set<SurveyRails.Rail> replaced) {
        for (var rail : old.rails) {
            if (replaced.contains(rail)) {
                boolean retainsEdge =
                        incoming.rails.stream().anyMatch(r -> r.edge().equals(rail.edge()));
                boolean externalConnection =
                        old.rails.stream()
                                .anyMatch(
                                        r ->
                                                r != rail
                                                        && !replaced.contains(r)
                                                        && connected(old, rail, r));
                if (!retainsEdge && externalConnection)
                    throw new IllegalArgumentException("重叠轨道的连接关系不同，无法按分段差异合并；可在选定底图上转录标注");
                continue;
            }
            for (var other : incoming.rails) {
                var range = rangeOn(rail, other);
                if (range == null
                        || Math.min(rail.hi(), range[1]) - Math.max(rail.lo(), range[0])
                                <= SurveyRails.EPS) continue;
                boolean differentCurve =
                        rail.source() != null
                                && other.source() != null
                                && !rail.source().curveShape().equals(other.source().curveShape());
                if (!rail.edge().equals(other.edge()) || differentCurve)
                    throw new IllegalArgumentException("重叠轨道未完整对应，无法按分段差异合并；可在选定底图上转录标注");
            }
        }
    }

    private static boolean connected(SurveyRails map, SurveyRails.Rail a, SurveyRails.Rail b) {
        for (boolean end : List.of(false, true))
            for (boolean start : List.of(false, true)) {
                if (!(end ? a.b() : a.a()).equals(start ? b.a() : b.b())) continue;
                String from = a.edge() + (end ? "+" : "-");
                String to = b.edge() + (start ? "+" : "-");
                String reverse =
                        b.edge() + (start ? "-" : "+") + ">" + a.edge() + (end ? "-" : "+");
                if (from.equals(to)
                        || map.turns.contains(from + ">" + to)
                        || map.turns.contains(reverse)) return true;
            }
        return false;
    }

    private static double[] rangeOn(SurveyRails.Rail rail, SurveyRails.Rail other) {
        if (rail.edge().equals(other.edge())) return new double[] {other.lo(), other.hi()};
        if (rail.source() == null
                || other.source() == null
                || !rail.source().straight()
                || !other.source().straight()) return null;
        double lo = other.source().at(other.lo()).along(rail.source().from(), rail.source().to());
        double hi = other.source().at(other.hi()).along(rail.source().from(), rail.source().to());
        return Double.isFinite(lo) && Double.isFinite(hi)
                ? new double[] {Math.min(lo, hi), Math.max(lo, hi)}
                : null;
    }

    private static boolean covered(SurveyRails.Rail rail, List<SurveyRails.Rail> incoming) {
        var ranges = new ArrayList<double[]>();
        for (var other : incoming) {
            var range = rangeOn(rail, other);
            if (range != null) ranges.add(range);
        }
        ranges.sort(Comparator.comparingDouble(r -> r[0]));
        double end = rail.lo();
        for (var range : ranges) {
            if (range[0] > end + SurveyRails.EPS) break;
            end = Math.max(end, range[1]);
            if (end >= rail.hi() - SurveyRails.EPS) return true;
        }
        return false;
    }
}
