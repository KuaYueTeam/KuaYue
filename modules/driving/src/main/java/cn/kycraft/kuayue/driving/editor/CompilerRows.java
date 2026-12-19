package cn.kycraft.kuayue.driving.editor;

import cn.kycraft.kuayue.driving.data.LkjData;
import cn.kycraft.kuayue.driving.data.LkjProjectEdits;
import cn.kycraft.kuayue.driving.data.LkjProjectEdits.Kind;
import cn.kycraft.kuayue.driving.data.LkjProjectEdits.Row;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.UUID;

/** The basic table retains signal sections and orders their contents by travelled distance. */
final class CompilerRows {
    private CompilerRows() {}

    static List<Row> ordered(LkjData.Project project, UUID routeId, Kind filter) {
        var route = project.routes().stream().filter(r -> r.id().equals(routeId)).findFirst().orElse(null);
        if (route == null) return List.of();
        var records = LkjProjectEdits.rows(project, routeId).stream()
                .filter(row -> row.kind() != Kind.SIGNAL
                        || route.signals().get(row.index()).direction() == route.direction())
                .toList();
        var byPosition = Comparator.comparingDouble((Row row) -> position(route, row))
                .thenComparingInt(row -> row.kind() == Kind.SIGNAL ? 0 : 1)
                .thenComparingInt(Row::index);
        if (filter != null) return records.stream().filter(row -> row.kind() == filter).sorted(byPosition).toList();
        var signals = records.stream().filter(row -> row.kind() == Kind.SIGNAL).sorted(byPosition).toList();
        var sections = new ArrayList<List<Row>>();
        for (int i = 0; i <= signals.size(); i++) sections.add(new ArrayList<>());
        for (var row : records) {
            if (row.kind() == Kind.ROUTE || row.kind() == Kind.SIGNAL) continue;
            int owner = -1;
            double at = position(route, row);
            for (int i = 0; i < signals.size(); i++) {
                if (position(route, signals.get(i)) <= at) owner = i;
                else break;
            }
            // A station-information record belongs to its explicit entry signal, even when
            // its centre is beyond another signal. It is not an independent signal row.
            if (row.kind() == Kind.STATION) {
                var station = route.stations().get(row.index()).stationId();
                for (int i = 0; i < signals.size(); i++) {
                    var signal = route.signals().get(signals.get(i).index());
                    if (signal.kind() == LkjData.SignalKind.ENTRY && station.equals(signal.stationId())) {
                        owner = i;
                        break;
                    }
                }
            }
            if (row.kind() == Kind.TRACK) {
                var entry = route.tracks().get(row.index()).entrySignalId();
                for (int i = 0; i < signals.size(); i++) {
                    if (route.signals().get(signals.get(i).index()).id().equals(entry)) {
                        owner = i;
                        break;
                    }
                }
            }
            sections.get(owner + 1).add(row);
        }
        var result = new ArrayList<Row>();
        sections.getFirst().sort(byPosition);
        result.addAll(sections.getFirst());
        var withinSection = Comparator.comparingInt((Row row) -> switch (row.kind()) {
            case STATION -> 0;
            case TRACK -> 1;
            default -> 2;
        }).thenComparing(byPosition);
        for (int i = 0; i < signals.size(); i++) {
            result.add(signals.get(i));
            sections.get(i + 1).sort(withinSection);
            result.addAll(sections.get(i + 1));
        }
        return List.copyOf(result);
    }

    static double position(LkjData.Route route, Row row) {
        double at = switch (row.kind()) {
            case STATION -> route.stations().get(row.index()).at();
            case SIGNAL -> route.signals().get(row.index()).at();
            case TRACK -> {
                var track = route.tracks().get(row.index());
                // A siding has its own distance axis. Its information belongs to the entry
                // signal in this table, not to the numerically similar point on the main line.
                yield route.signals().stream().filter(signal -> signal.id().equals(track.entrySignalId()))
                        .mapToDouble(LkjData.Signal::at).findFirst().orElse(Double.NaN);
            }
            case MILEAGE -> edge(route, route.mileage().get(row.index()).from(), route.mileage().get(row.index()).to());
            case GRADE -> edge(route, route.grades().get(row.index()).from(), route.grades().get(row.index()).to());
            case LIMIT -> edge(route, route.limits().get(row.index()).from(), route.limits().get(row.index()).to());
            case BOUNDARY -> route.boundaries().get(row.index()).at();
            case CURVE -> edge(route, route.curves().get(row.index()).from(), route.curves().get(row.index()).to());
            case FACILITY -> edge(route, route.facilities().get(row.index()).from(), route.facilities().get(row.index()).to());
            case CORRECTION -> route.corrections().get(row.index()).at();
            case NEUTRAL -> {
                var section = route.neutralSections().get(row.index());
                if (section.from() != null && section.to() != null) yield edge(route, section.from(), section.to());
                yield section.markers().stream().mapToDouble(Double::doubleValue)
                        .map(value -> route.direction().sign() * value).min().orElse(Double.NaN) * route.direction().sign();
            }
            case CONNECTION, CHOICE -> {
                int index = row.kind() == Kind.CHOICE ? row.index() / 10000 : row.index();
                UUID signalId = route.connections().get(index).switchSignalId();
                yield route.signals().stream().filter(signal -> signal.id().equals(signalId))
                        .mapToDouble(LkjData.Signal::at).findFirst().orElse(Double.NaN);
            }
            case COMBINATION -> {
                UUID signalId = route.combinations().get(row.index()).switchSignalId();
                yield route.signals().stream().filter(signal -> signal.id().equals(signalId))
                        .mapToDouble(LkjData.Signal::at).findFirst().orElse(Double.NaN);
            }
            case BRANCH -> branchPosition(route, row);
            default -> 0;
        };
        return Double.isFinite(at) ? route.direction().sign() * at : Double.POSITIVE_INFINITY;
    }

    /**
     * A branch row belongs to the source stock's own exit signal, which closes the branch window.
     * The row carries that stock identity, so the position never depends on a filtered index.
     */
    private static double branchPosition(LkjData.Route route, Row row) {
        UUID trackId;
        try {
            trackId = UUID.fromString(row.values().getFirst());
        } catch (RuntimeException invalid) {
            return Double.NaN;
        }
        var track = route.tracks().stream().filter(value -> value.id().equals(trackId))
                .findFirst().orElse(null);
        if (track == null) return Double.NaN;
        // A side stock's exit signal sits on its own path, so fall back to the entry signal that
        // is displayed on this route; the row still sorts in the same section as its stock.
        for (var id : List.of(track.exitSignalId(), track.entrySignalId())) {
            var at = route.signals().stream().filter(signal -> signal.id().equals(id))
                    .mapToDouble(LkjData.Signal::at).findFirst();
            if (at.isPresent()) return at.getAsDouble();
        }
        return Double.NaN;
    }

    private static double edge(LkjData.Route route, double from, double to) {
        return route.direction() == LkjData.Direction.FORWARD ? from : to;
    }

    static double positionAtKilometre(LkjData.Route route, double kilometre) {
        var positions = new ArrayList<Double>();
        for (var segment : route.mileage()) {
            if (segment.sign() == 0) continue;
            double at = segment.from() + (kilometre - segment.kilometreAtFrom()) * 1000 / segment.sign();
            if (at < segment.from() - 1e-6 || at > segment.to() + 1e-6) continue;
            at = Math.clamp(at, segment.from(), segment.to());
            if (!Double.isFinite(at) || Math.abs(route.kilometre(at) - kilometre) >= 1e-8) continue;
            double candidate = at;
            if (positions.stream().noneMatch(existing -> Math.abs(existing - candidate) < 1e-6)) positions.add(at);
        }
        if (positions.size() != 1) throw new IllegalArgumentException(
                net.minecraft.network.chat.Component.translatable(positions.isEmpty()
                        ? "screen.kuayue.compiler.kilometre_out_of_range"
                        : "screen.kuayue.compiler.kilometre_ambiguous").getString());
        return positions.getFirst();
    }
}
