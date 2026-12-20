package cn.kycraft.kuayue.interlocking.survey;

import static cn.kycraft.kuayue.interlocking.survey.SurveyRails.*;

import java.util.*;

/** Offline measurements within the selected line, station approach and stock corridors. */
public final class StockMeasurements {
    private StockMeasurements() {}

    public record Distances(double mainToEntry, double sidingToEntry) {
        public double correction() {
            return sidingToEntry - mainToEntry;
        }
    }

    public static Optional<Distances> correction(SurveyRails snapshot, List<Leg> allowed,
            Gate entry, Gate mainExit, Gate sidingExit) {
        if (entry == null || mainExit == null || sidingExit == null
                || !entry.entry() || !mainExit.exit() || !sidingExit.exit()) return Optional.empty();
        var map = snapshot.restrictedTo(allowed);
        var main = distance(map, mainExit.point(), entry.point());
        var siding = distance(map, sidingExit.point(), entry.point());
        if (main.isEmpty() || siding.isEmpty()) return Optional.empty();
        return Optional.of(new Distances(main.getAsDouble(), siding.getAsDouble()));
    }

    private static OptionalDouble distance(SurveyRails map, Point from, Point to) {
        if (PaperNetwork.matches(from, to)) return OptionalDouble.of(0);
        var path = map.shortest(List.of(from, to), Arrays.asList(null, null), l -> true, l -> true, false);
        return path.legs().isEmpty() ? OptionalDouble.empty()
                : OptionalDouble.of(StationSheet.length(path.legs()));
    }

    public static boolean containsStock(List<Leg> path, List<Leg> stock) {
        return !stock.isEmpty() && stock.stream().allMatch(s -> {
            double covered = path.stream().filter(p -> p.edge().equals(s.edge()))
                    .mapToDouble(p -> Math.max(0, Math.min(Math.max(s.from(), s.to()), Math.max(p.from(), p.to()))
                            - Math.max(Math.min(s.from(), s.to()), Math.min(p.from(), p.to())))).sum();
            return Math.abs(covered - s.length()) < EPS;
        });
    }

    public static Gate directionalGate(SurveyRails map, List<Leg> path, SignalKind kind) {
        var matches = map.gates.stream().filter(g -> g.kind() == kind
                && path.stream().anyMatch(l -> l.contains(g.point()) && g.forward() == (l.to() > l.from())))
                .toList();
        return matches.size() == 1 ? matches.getFirst() : null;
    }

    public static Gate stockExit(SurveyRails map, List<Leg> path, SurveyDocument.Stock stock) {
        return stockExit(map, path, stock.path());
    }

    public static Gate stockExit(SurveyRails map, List<Leg> path, List<Leg> stock) {
        var matches = map.gates.stream().filter(Gate::exit)
                .filter(g -> !SurveyRails.offsets(stock, g.point()).isEmpty())
                .filter(g -> path.stream().anyMatch(l -> l.contains(g.point()) && g.forward() == (l.to() > l.from())))
                .toList();
        return matches.size() == 1 ? matches.getFirst() : null;
    }
}
