package cn.kycraft.kuayue.interlocking.survey;

import static cn.kycraft.kuayue.interlocking.survey.SurveyRails.*;

import cn.kycraft.kuayue.interlocking.survey.SurveyDocument.Route;

import java.util.*;

/**
 * Piecewise unit-gradient mileage. A calibration is effective from its own cross section onwards.
 */
public final class PaperMileage {
    public record Calibration(double distance, long mm, int direction) {
        public Calibration(double distance, long mm) {
            this(distance, mm, 0);
        }
    }

    public record Reading(Long before, Long after) {
        public String display() {
            if (after == null) return "待定";
            String value = format(after);
            return before == null || before.equals(after) ? value : format(before) + " | " + value;
        }
    }

    /** Travel distance always increases. Line position runs backwards after a physical reversal. */
    record Axis(List<Double> ends, double length) {
        static Axis of(List<Leg> path) {
            var ends = new ArrayList<Double>();
            Leg previous = null;
            double distance = 0;
            for (var leg : path) {
                if (previous != null
                        && previous.edge().equals(leg.edge())
                        && Math.abs(previous.to() - leg.from()) < EPS
                        && !sameDirection(previous, leg)) ends.add(distance);
                distance += leg.length();
                previous = leg;
            }
            ends.add(distance);
            return new Axis(List.copyOf(ends), distance);
        }

        double position(double distance) {
            double start = 0, position = 0, sign = 1;
            for (double end : ends) {
                if (distance <= end) return position + sign * (distance - start);
                position += sign * (end - start);
                sign = -sign;
                start = end;
            }
            return position;
        }

        OptionalDouble firstDistance(double position) {
            double start = 0, origin = 0, sign = 1;
            for (double end : ends) {
                double distance = start + sign * (position - origin);
                if (distance >= start - EPS && distance <= end + EPS)
                    return OptionalDouble.of(distance);
                origin += sign * (end - start);
                sign = -sign;
                start = end;
            }
            return OptionalDouble.empty();
        }
    }

    private record Reference(double local, UUID visit, double other, PaperMileage source) {}

    private final List<Reference> refs = new ArrayList<>();

    void reference(double local, UUID visit, double other, PaperMileage source) {
        refs.add(new Reference(axis.position(local), visit, source.axis.position(other), source));
        refs.sort(Comparator.comparingDouble(Reference::local));
    }

    final List<Calibration> marks;
    final int sign;
    private final Axis axis;

    PaperMileage(List<Calibration> marks, int sign, Axis axis) {
        this.marks =
                marks.stream().sorted(Comparator.comparingDouble(Calibration::distance)).toList();
        this.sign = Integer.signum(sign);
        this.axis = axis;
    }

    static List<Calibration> calibration(Route r, List<Leg> path) {
        var out = new ArrayList<Calibration>();
        for (var m : r.mileage) {
            if (m.pending) continue;
            var at = offsets(path, m.point);
            if (at.isEmpty()) continue;
            out.add(new Calibration(at.getFirst(), m.millimetres));
            if (m.after != null) out.add(new Calibration(at.getFirst(), m.after));
        }
        return out;
    }

    public static PaperMileage between(List<Leg> path, long start, long end) {
        var axis = Axis.of(path);
        return new PaperMileage(List.of(new Calibration(0, start), new Calibration(axis.length(), end)),
                Long.compare(end, start), axis);
    }

    static PaperMileage local(Route r) {
        var path = StationSheet.pathOf(r);
        var axis = Axis.of(path);
        return new PaperMileage(
                calibration(r, path).stream()
                        .map(m -> new Calibration(axis.position(m.distance), m.mm))
                        .toList(),
                r.sign(),
                axis);
    }

    public Reading at(double distance) {
        if (distance < -EPS || distance > axis.length + EPS) return new Reading(null, null);
        return atPosition(axis.position(distance));
    }

    private Reading atPosition(double distance) {
        Long before = null, after = null;
        for (var mark : marks) {
            if (mark.distance > distance + EPS) break;
            if (Math.abs(distance - mark.distance) <= EPS) before = after;
            after = direction(mark) == 0 && Math.abs(distance - mark.distance) > EPS ? null
                    : mark.mm + direction(mark) * Math.round((distance - mark.distance) * 1000);
        }
        if (after != null) return new Reading(before, after);
        Reference prior = null;
        for (var ref : refs) {
            if (Math.abs(distance - ref.local) < EPS) return ref.source.atPosition(ref.other);
            if (ref.local < distance) {
                prior = ref;
                continue;
            }
            if (prior == null || !prior.visit.equals(ref.visit)) break;
            double lo = Math.min(prior.other, ref.other), hi = Math.max(prior.other, ref.other);
            if (ref.source.marks.stream()
                    .anyMatch(
                            m ->
                                    m.distance > lo + EPS
                                            && m.distance <= hi + EPS
                                            && ref.source.atPosition(m.distance).before() != null
                                            && !Objects.equals(
                                                    ref.source.atPosition(m.distance).before(),
                                                    m.mm))) break;
            double f = (distance - prior.local) / (ref.local - prior.local);
            return ref.source.atPosition(prior.other + f * (ref.other - prior.other));
        }
        return new Reading(null, null);
    }

    public List<Double> find(long mm) {
        return positions(mm).stream()
                .map(axis::firstDistance)
                .flatMapToDouble(OptionalDouble::stream)
                .sorted()
                .boxed()
                .toList();
    }

    private Set<Double> positions(long mm) {
        var found = new TreeSet<Double>();
        for (int i = 0; i < marks.size(); i++) {
            var mark = marks.get(i);
            double end =
                    i + 1 < marks.size() ? marks.get(i + 1).distance : Double.POSITIVE_INFINITY;
            if (direction(mark) == 0 && mm != mark.mm) continue;
            double d = mark.distance + direction(mark) * (mm - mark.mm) / 1000d;
            if (d >= mark.distance - EPS && d <= end + EPS && axis.firstDistance(d).isPresent())
                found.add(d);
        }
        for (var r : refs) if (Objects.equals(atPosition(r.local).after, mm)) found.add(r.local);
        for (int i = 1; i < refs.size(); i++) {
            var a = refs.get(i - 1);
            var b = refs.get(i);
            if (!a.visit.equals(b.visit) || Math.abs(a.other - b.other) < EPS) continue;
            for (double d : a.source.positions(mm)) {
                double f = (d - a.other) / (b.other - a.other);
                if (f <= 0 || f >= 1) continue;
                double x = a.local + f * (b.local - a.local);
                if (Objects.equals(atPosition(x).after, mm)) found.add(x);
            }
        }
        return found;
    }

    public static String format(long millimetres) {
        long m = Math.abs(millimetres);
        String value =
                "K"
                        + (millimetres < 0 ? "-" : "")
                        + m / 1_000_000
                        + "+"
                        + String.format(Locale.ROOT, "%03d", m / 1000 % 1000);
        return m % 1000 == 0 ? value : value + String.format(Locale.ROOT, ".%03d", m % 1000);
    }

    private int direction(Calibration mark) {
        return mark.direction == 0 ? sign : mark.direction;
    }

    static Long parseMileage(String s) {
        if (!s.matches("K?-?[0-9]{1,9}\\+[0-9]{3}(\\.[0-9]{1,3})?")) return null;
        var parts = s.replace("K", "").split("\\+");
        long value =
                Math.abs(Long.parseLong(parts[0])) * 1_000_000
                        + new java.math.BigDecimal(parts[1]).movePointRight(3).longValueExact();
        return parts[0].startsWith("-") ? -value : value;
    }
}
