package cn.kycraft.kuayue.driving.data;

import static cn.kycraft.kuayue.driving.data.LkjData.*;
import static cn.kycraft.kuayue.interlocking.survey.SurveyRails.EPS;

import cn.kycraft.kuayue.interlocking.survey.PaperNetwork;
import java.util.*;

/** A surveyed line can stop at the centre of a stock, before the departure signal on the next line. */
final class LkjStationTransfer {
    private LkjStationTransfer() {}

    private static double centre(Route route, UUID station) {
        return route.stations().stream().filter(s -> station.equals(s.stationId())).mapToDouble(StationPoint::at)
                .findFirst().orElse(Double.NaN);
    }

    static Signal exit(Project project, Route from, Route to) {
        if (to == null || from.direction() != Direction.FORWARD || to.direction() != Direction.FORWARD
                || Objects.equals(from.lineId(), to.lineId())) return null;
        var station = from.endStationId();
        double at = centre(to, station);
        if (!Double.isFinite(at) || !(Math.abs(centre(from, station) - from.length()) < EPS)) return null;
        var before = project.survey().path(from.id()).orElse(null);
        var after = project.survey().path(to.id()).orElse(null);
        if (before == null || after == null) return null;
        var end = before.pointAt(from.length()).orElse(null);
        var start = after.pointAt(at).orElse(null);
        if (end == null || start == null || !end.sheetId().equals(start.sheetId())
                || !PaperNetwork.matches(end.point(), start.point())) return null;
        var a = before.sections().getLast().legs().getLast();
        double cursor = 0;
        for (var section : after.sections()) {
            for (var b : section.legs()) {
                cursor += b.length();
                if (cursor <= at + EPS) continue;
                if (!a.edge().equals(b.edge()) || (a.to() - a.from()) * (b.to() - b.from()) <= 0) return null;
                return LkjBranches.exits(to, station).stream().filter(s -> s.at() > at + EPS && s.sourceSignalId() != null)
                        .findFirst().orElse(null);
            }
        }
        return null;
    }

    static boolean ahead(Connection c) {
        return c.signalled() && c.leaving() != null;
    }

    static Project compile(Project project) {
        if (project.routes().stream().noneMatch(r -> r.connections().stream().anyMatch(LkjStationTransfer::ahead)))
            return project;
        var extensions = new HashMap<UUID, LkjSurveyData.Path>();
        var routes = new ArrayList<Route>();
        for (var route : project.routes()) routes.add(extend(project, route, extensions));
        var survey = project.survey();
        var snapshots = survey.snapshots().stream().map(s -> new LkjSurveyData.Snapshot(s.journeyId(),
                s.paths().stream().map(p -> extensions.getOrDefault(p.routeId(), p)).toList())).toList();
        return new Project(project.id(), project.name(), project.outputDirectory(), project.stations(),
                routes, project.journeys(), project.surveyEdits(), new LkjSurveyData(survey.library(), snapshots));
    }

    /** Materialise only the travelled approach on the train copy. The two drawings remain independent. */
    private static Route extend(Project project, Route a, Map<UUID, LkjSurveyData.Path> extensions) {
        var pending = a.connections().stream().filter(LkjStationTransfer::ahead).toList();
        if (pending.isEmpty()) return a;
        var link = pending.stream().filter(c -> c.kind() == ChoiceKind.TRANSFER).findFirst()
                .orElseThrow(() -> new IllegalArgumentException("站中心接续缺少默认转移"));
        if (link.choices().size() != 1) throw new IllegalArgumentException("站中心接续须有唯一默认去向");
        var choice = link.choices().getFirst();
        var b = project.route(choice.routeId()).orElse(null);
        var exit = exit(project, a, b);
        if (exit == null || !exit.id().equals(choice.targetSignalId()) || Math.abs(exit.at() - choice.entryAt()) > EPS)
            throw new IllegalArgumentException("交路 " + a.number() + " 站中心与目标出站信号机之间的接续已失效");
        double begin = centre(b, a.endStationId()), cut = exit.at();
        var approach = project.survey().path(a.id()).orElseThrow();
        extensions.put(a.id(), approach.append(project.survey().path(b.id()).orElseThrow(), begin, cut));
        double offset = a.length() - begin, length = offset + cut;
        var mileage = new ArrayList<>(a.mileage());
        // Do not apply a calibration beyond the terminating line. Continue the incoming reading
        // up to the exit. The outgoing piece then uses its own distance and calibrations.
        a.mileageAt(a.length()).ifPresent(last -> mileage.add(new Mileage(a.length(), length,
                a.kilometre(a.length()), last.sign())));
        var signals = new ArrayList<>(a.signals());
        var corrections = new ArrayList<>(a.corrections());
        for (var s : b.signals()) {
            if (s.at() < begin || s.at() > cut || signals.stream().anyMatch(other -> other.equipment().equals(s.equipment())))
                continue;
            var copied = new Signal(s.id(), s.number(), s.kind(), s.direction(), offset + s.at(),
                    s.stationId(), s.sourceSignalId(), s.huAdvance());
            signals.add(copied);
            // The outgoing route owns the exit at the splice.
            if (s.at() < cut)
                for (var point : b.corrections()) if (point.signalId().equals(s.id()))
                    corrections.add(new Correction(point.id(), copied, point.automatic()));
        }
        var grades = new ArrayList<>(a.grades());
        for (var g : b.grades()) if (g.to() > begin && g.from() < cut)
            grades.add(new Grade(offset + Math.max(begin, g.from()), offset + Math.min(cut, g.to()), g.perMille()));
        var limits = new ArrayList<>(a.limits());
        for (var v : b.limits()) if (v.to() > begin && v.from() < cut)
            limits.add(new SpeedLimit(offset + Math.max(begin, v.from()), offset + Math.min(cut, v.to()), v.kmh()));
        var curves = new ArrayList<>(a.curves());
        for (var v : b.curves()) if (v.to() > begin && v.from() < cut)
            curves.add(new Curve(v.id(), offset + Math.max(begin, v.from()), offset + Math.min(cut, v.to()), v.radius(), v.right()));
        var facilities = new ArrayList<>(a.facilities());
        for (var v : b.facilities()) if (Math.max(v.from(), v.to()) >= begin && v.from() < cut)
            facilities.add(new Facility(v.id(), v.kind(), v.name(), offset + Math.max(begin, v.from()), offset + Math.min(cut, v.to())));
        var neutral = new ArrayList<>(a.neutralSections());
        for (var n : b.neutralSections()) {
            var markers = n.markers().stream().filter(m -> m >= begin && m < cut).map(m -> offset + m).toList();
            if (n.from() != null && n.to() != null && n.to() > begin && n.from() < cut)
                neutral.add(new NeutralSection(n.id(), n.direction(), offset + Math.max(begin, n.from()), offset + Math.min(cut, n.to()), markers));
            else if (!markers.isEmpty()) neutral.add(new NeutralSection(n.id(), n.direction(), null, null, markers));
        }
        var boundaries = new ArrayList<>(a.boundaries());
        for (var v : b.boundaries()) if (v.at() >= begin && v.at() < cut)
            boundaries.add(new Boundary(v.id(), v.stationId(), v.direction(), offset + v.at()));
        var connections = new ArrayList<Connection>();
        for (var c : a.connections()) {
            if (!ahead(c)) { connections.add(c); continue; }
            if (!c.switchSignalId().equals(link.switchSignalId()) || c.leaving() != a.direction())
                throw new IllegalArgumentException("站中心接续的出站信号机不一致");
            var entries = c.choices().stream().map(v -> {
                if (v.routeId().equals(a.id()) && v.number() == 0)
                    return new Choice(v.id(), 0, v.name(), a.id(), length, a.direction(), exit.id());
                var other = exit(project, a, project.route(v.routeId()).orElse(null));
                if (other == null || !other.equipment().equals(exit.equipment()) || !other.id().equals(v.targetSignalId()))
                    throw new IllegalArgumentException("站中心接续的目标径路没有共同出站信号机");
                return v;
            }).toList();
            connections.add(new Connection(c.id(), c.previousSignalId(), exit.id(), c.kind(), c.defaultChoiceId(), entries));
        }
        return new Route(a.id(), a.number(), a.name(), length, a.direction(), a.startStationId(), a.endStationId(),
                mileage, grades, limits, signals, a.stations(), boundaries, neutral, curves, facilities, corrections,
                connections, a.journeyId(), a.lineDirection(), a.lineId(), a.lineName(), a.tracks(), a.combinations());
    }
}
