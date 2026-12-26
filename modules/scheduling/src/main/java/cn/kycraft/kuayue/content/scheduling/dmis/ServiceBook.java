package cn.kycraft.kuayue.content.scheduling.dmis;

import static cn.kycraft.kuayue.content.scheduling.dmis.DispatchPlan.*;

import java.time.LocalDate;
import java.util.*;

/** One override per service, independent of which day the dispatcher happened to edit.
 * Unmodified services come from the edition effective on their day of origin. */
final class ServiceBook {
    private record Entry(String reference, Train train) {
        int shift(String date) {
            return Math.toIntExact((LocalDate.parse(reference).toEpochDay()
                    - LocalDate.parse(date).toEpochDay()) * 1440L);
        }

        boolean intersects(String date) {
            int minutes = shift(date);
            return train.start().arr + minutes < 1440 && train.end().dep + minutes >= 0;
        }
    }

    private final Map<String, Entry> edits = new LinkedHashMap<>();
    private final Set<String> deleted = new HashSet<>();
    private final Set<String> removedCalls = new HashSet<>();
    private String rulesDate;
    private final Map<String, Period> suspensions = new TreeMap<>();
    private final Map<String, Extra> templates = new TreeMap<>();

    boolean removed(String key) {
        return removedCalls.contains(key);
    }

    void record(DispatchPlan day, Train train) {
        edits.put(train.runKey, new Entry(day.date, train));
        deleted.remove(train.runKey);
        for (var c : train.calls) removedCalls.remove(c.key);
    }

    private static int ensureSite(DispatchPlan target, Site site) {
        int row = target.row(site.id());
        if (row >= 0) {
            if (!target.sites.get(row).equals(site))
                target.sites.set(row, StationNetwork.merge(target.sites.get(row), site, "跨日计划"));
            return row;
        }
        target.sites.add(site);
        return target.sites.size() - 1;
    }

    static Train project(DispatchPlan source, Train train, DispatchPlan target, int shift) {
        var result = PlanFile.copy(train);
        for (int i = 0; i < result.calls.size(); i++) {
            var c = result.calls.get(i);
            if (i + 1 < result.calls.size()) {
                int next = result.calls.get(i + 1).row;
                for (var link : source.network.resolve(source, c.row, next, c.path)) {
                    ensureSite(target, source.sites.get(source.row(link.to())));
                    target.network.add(link);
                }
            }
            c.row = ensureSite(target, source.sites.get(c.row));
            c.move(shift);
            c.plannedArr += shift;
            c.plannedDep += shift;
        }
        return result;
    }

    private void rules(DispatchPlan day, Map<String, DispatchPlan> days) {
        day.suspended = new TreeMap<>(suspensions);
        day.extra = new TreeMap<>();
        templates.forEach((number, extra) -> day.extra.put(number, new Extra(extra.dates(),
                project(days.get(rulesDate), extra.train(), day, 0))));
    }

    void populate(DispatchPlan day, Map<String, DispatchPlan> days) {
        rules(day, days);
        day.trains.removeIf(t -> edits.containsKey(t.runKey) || deleted.contains(t.runKey));
        for (var entry : edits.values()) {
            if (!entry.intersects(day.date)) continue;
            var source = days.get(entry.reference);
            day.trains.add(project(source, entry.train, day, entry.shift(day.date)));
        }
        day.trains.removeIf(t -> !day.date.equals(t.serviceDate) && day.suspended(t));
    }

    private ServiceBook() {}

    private ServiceBook(ServiceBook previous) {
        edits.putAll(previous.edits);
        deleted.addAll(previous.deleted);
        removedCalls.addAll(previous.removedCalls);
        rulesDate = previous.rulesDate;
        templates.putAll(previous.templates);
        suspensions.putAll(previous.suspensions);
    }

    static ServiceBook empty() { return new ServiceBook(); }

    record Update(ServiceBook book, Map<String, DispatchPlan> pages) {}

    /** Stage every affected view and check its wire/save representation before replacing anything. */
    Update stage(Map<String, DispatchPlan> days, Map<String, DispatchPlan> originals,
                 DispatchPlan old, DispatchPlan next) {
        var book = new ServiceBook(this);
        var changed = new HashSet<String>();
        var previous = new LinkedHashMap<String, Train>();
        for (var t : old.trains) previous.put(t.runKey, t);
        var rulesChanged = !old.suspended.equals(next.suspended)
                || !DispatchCentre.JSON.toJson(old.extra).equals(DispatchCentre.JSON.toJson(next.extra));
        if (rulesChanged) {
            book.rulesDate = next.date;
            book.templates.clear();
            next.extra.replaceAll((key, extra) -> {
                var t = PlanFile.template(extra.train());
                next.network.bind(next, t);
                return new Extra(extra.dates(), t);
            });
            book.templates.putAll(next.extra);
            book.suspensions.clear();
            book.suspensions.putAll(next.suspended);
        }
        for (var t : next.trains) {
            var before = previous.remove(t.runKey);
            if (before != null && PlanFile.same(before, t)) continue;
            if (before != null) for (var c : before.calls) book.removedCalls.add(c.key);
            changed.add(t.runKey);
            book.record(next, t);
        }
        for (var t : previous.values()) {
            changed.add(t.runKey);
            book.edits.remove(t.runKey);
            book.deleted.add(t.runKey);
            for (var c : t.calls) book.removedCalls.add(c.key);
        }
        // Transferred calls in a split can occur on either side of a removed run.
        for (var t : next.trains) for (var c : t.calls) book.removedCalls.remove(c.key);
        PlanFile.decode(PlanFile.encode(next));
        var pages = new LinkedHashMap<String, DispatchPlan>();
        pages.put(next.date, next);
        for (var day : days.values()) {
            if (day == old) continue;
            if (!rulesChanged && day.trains.stream().noneMatch(t -> changed.contains(t.runKey))
                    && changed.stream().map(book.edits::get).filter(Objects::nonNull)
                            .noneMatch(e -> e.intersects(day.date))) continue;
            var view = PlanFile.decode(PlanFile.encode(day));
            view.trains.clear();
            for (var t : originals.get(day.date).trains) view.trains.add(PlanFile.copy(t));
            book.populate(view, days);
            view.revision++;
            PlanFile.decode(PlanFile.encode(view));
            pages.put(view.date, view);
        }
        return new Update(book, pages);
    }
}
