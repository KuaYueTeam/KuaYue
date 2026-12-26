package cn.kycraft.kuayue.content.scheduling.dmis;

import static cn.kycraft.kuayue.content.scheduling.dmis.DispatchCentre.midnight;
import static cn.kycraft.kuayue.content.scheduling.dmis.DispatchPlan.*;

import cn.kycraft.kuayue.content.scheduling.diagram.Conflict;
import cn.kycraft.kuayue.content.scheduling.diagram.Timetable;
import cn.kycraft.kuayue.time.RailwayClock;

import java.time.LocalDate;
import java.util.*;

/** Reuse the compiler's occupancy and possession checks with the adjusted railway seconds. */
final class ReleaseCheck {
    private static final int PAGE = 64;
    record Page(List<String> rows, int index, boolean more) {}
    record Pending(UUID id, DispatchPlan plan, long revision, Set<UUID> selected, long start, long end,
                   String operator, Page page) {
        boolean matches(String token, DispatchPlan current, String duty) {
            return id.toString().equals(token) && current == plan && revision == current.revision
                    && operator.equals(duty);
        }
    }

    private record Section(UUID path, UUID a, UUID b) {}
    private record Resource(int route, int row) {}
    private record Point(String number, String place) {}

    private final Map<Section, Resource> sections = new HashMap<>();
    private final Conflict.Usage usage;
    private final List<Point> points = new ArrayList<>();
    private final Timetable.Job job;
    private final int base;
    private final long midnight;

    ReleaseCheck(Timetable.Result data, DispatchPlan sheet, Set<UUID> selected, long start, long end) {
        usage = new Conflict.Usage(data.routes());
        job = data.job();
        base = Math.toIntExact(LocalDate.parse(sheet.date).toEpochDay() - LocalDate.parse(job.date()).toEpochDay());
        midnight = midnight(sheet.date);
        for (int i = 0; i < data.routes().size(); i++) {
            var line = data.routes().get(i).line();
            for (int j = 0; j < line.sections().size(); j++) {
                var a = line.stations().get(j).id();
                var b = line.stations().get(j + 1).id();
                sections.put(new Section(StationNetwork.id(line), a, b), new Resource(i, j));
            }
        }
        long left = start - midnight, right = end - midnight;
        for (var t : sheet.trains) {
            if (sheet.suspended(t)) continue;
            boolean hidden = sheet.options.contains("保密/" + t.number);
            for (int i = 0; i < t.calls.size(); i++) {
                var c = t.calls.get(i);
                var site = sheet.sites.get(c.row);
                int arr = c.arr * 60 + c.arrSecond, dep = c.dep * 60 + c.depSecond;
                boolean here = !hidden && selected.contains(site.id()) && dep * 1000L >= left && arr * 1000L < right;
                usage.platform(site.id(), site.stock(c.track), point(t, site.name() + " " + c.track), arr, dep, here);
                if (i + 1 == t.calls.size()) continue;
                var next = t.calls.get(i + 1);
                int until = next.arr * 60 + next.arrSecond;
                boolean there = !hidden && selected.contains(sheet.sites.get(next.row).id())
                        && next.dep * 60000L + next.depSecond * 1000L >= left && until * 1000L < right;
                var links = sheet.network.resolve(sheet, c.row, next.row, c.path);
                int span = links.stream().mapToInt(StationNetwork.Link::minutes).sum();
                int elapsed = 0, time = dep;
                for (var link : links) {
                    var key = link.up() ? new Section(link.path(), link.to(), link.from())
                            : new Section(link.path(), link.from(), link.to());
                    var resource = sections.computeIfAbsent(key, k -> new Resource(-1, sections.size()));
                    elapsed += link.minutes();
                    int arrival = dep + (int) ((long) (until - dep) * elapsed / span);
                    String label = sheet.sites.get(sheet.row(link.from())).name() + "—"
                            + sheet.sites.get(sheet.row(link.to())).name() + " " + link.line();
                    usage.section(resource.route, resource.row, point(t, label), time, arrival, link.up(), here || there);
                    time = arrival;
                }
            }
        }
    }

    private Conflict.Position point(Train t, String place) {
        var position = new Conflict.Position(new Timetable.Entry(points.size(), 0, 0), 0);
        points.add(new Point(t.number, place));
        return position;
    }

    private String describe(Conflict c) {
        var first = points.get(c.first().entry().requestIndex());
        String trains = first.number;
        if (c.second() != null) trains += " / " + points.get(c.second().entry().requestIndex()).number;
        String gap = c.kind() == Conflict.Kind.WORK || c.kind() == Conflict.Kind.OPPOSING
                ? "重叠 " + c.actual() + " 秒"
                : "间隔 " + c.actual() + " 秒，要求 " + c.required() + " 秒";
        return RailwayClock.displaySecond(midnight + c.time() * 1000L) + "  " + c.kind().label + "  "
                + first.place + "  " + trains + "  " + gap;
    }

    Page page(int index) {
        if (index < 0) throw new IllegalArgumentException("请核对页码");
        var rows = new ArrayList<String>();
        int[] skip = {Math.multiplyExact(index, PAGE)};
        usage.inspect(job, base, conflict -> {
            if (skip[0]-- <= 0) rows.add(describe(conflict));
        }, () -> rows.size() > PAGE);
        return new Page(List.copyOf(rows.subList(0, Math.min(rows.size(), PAGE))), index, rows.size() > PAGE);
    }
}
