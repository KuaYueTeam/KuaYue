package cn.kycraft.kuayue.interlocking.design;

import cn.kycraft.kuayue.interlocking.survey.*;

import cn.kycraft.kuayue.interlocking.signal.RouteIndicator;
import cn.kycraft.kuayue.interlocking.signal.SignalConfiguration;
import cn.kycraft.kuayue.interlocking.plan.InterlockingPlan.Way;

import java.util.*;

/** Route selection precedes aspect selection. Installed lenses can only validate the result. */
public final class Departure6502 {
    /**
     * Aspect count describes the display system. With no routes it is only a lens-based
     * candidate (four with yellow, two otherwise). All sets contain exit ids. Alternate
     * exits use double green when primary and secondary groups coexist. Reverse exits use
     * an incoming station end and always join the outlets requiring a route indicator.
     * Reverse running permission is checked separately.
     */
    public record Display(
            int aspects, Set<String> alternate, Set<String> reverse, Set<String> outlets) {
        /** Whether any exit requires the second green lamp. */
        public boolean dual() {
            return !alternate.isEmpty();
        }

        /** Possible aspects for an exit id, independent of live field indications. */
        public String aspect(String id) {
            if (alternate.contains(id)) return "LL";
            return switch (aspects) {
                case 4 -> "L / LU / U";
                case 3 -> "L / U";
                default -> "L";
            };
        }
    }

    private final InterlockingProject project;
    private final String area;

    /** Scope departure selection to a single station area of this project. */
    public Departure6502(InterlockingProject project, String area) {
        this.project = project;
        this.area = area;
    }

    /** Enabled station departures starting at this signal and ending at a station end. */
    public List<Way> ways(String s) {
        return project.plan.ways.values().stream()
                .filter(
                        w ->
                                w.area().equals(area)
                                        && !w.block()
                                        && w.from().equals(s)
                                        && project.enabledRoutes.contains(w.id())
                                        && project.station.ends.containsKey(w.to()))
                .toList();
    }

    /**
     * Classify a single signal using its enabled departures from {@link #ways}.
     * A non-automatic exit is secondary alongside automatic exits or if marked minor.
     * @throws IllegalArgumentException for invalid exits, missing required yellow or double
     * green lenses, or an incompatible indicator direction count
     */
    public Display classify(String signal, List<Way> ways) {
        return classify(signal, ways, project.station);
    }

    Display classify(String signal, List<Way> ways, StationDesign station) {
        var exits = ways.stream().map(Way::to).distinct().toList();
        var gate = project.plan.signals.get(signal);
        int installed =
                gate.configuration() == null
                        ? SignalConfiguration.AUTO
                        : gate.configuration().indicator();
        for (String id : exits) {
            String reason = station.problem(id);
            if (!reason.isEmpty())
                throw new IllegalArgumentException(project.name(id) + " · " + reason);
        }
        boolean auto = exits.stream().anyMatch(id -> station.profile(id).equipment().automatic());
        boolean four =
                exits.stream()
                        .anyMatch(
                                id ->
                                        station.profile(id).equipment()
                                                == StationDesign.BlockEquipment.AUTO_FOUR);
        Set<String> alternate = new LinkedHashSet<>(),
                reverse = new LinkedHashSet<>(),
                indicate = new LinkedHashSet<>();
        var groups = new LinkedHashMap<Boolean, List<String>>();
        for (var id : exits) {
            var profile = station.profile(id);
            boolean secondary = !profile.equipment().automatic() && (auto || profile.minor());
            groups.computeIfAbsent(secondary, k -> new ArrayList<>()).add(id);
            if (station.use(id) == StationDesign.Use.IN) reverse.add(id);
        }
        if (groups.containsKey(true) && groups.containsKey(false))
            alternate.addAll(groups.get(true));
        for (var members : groups.values()) {
            var lines = members.stream().map(station::linesForDisplay).toList();
            boolean otherLines = false;
            for (int i = 0; i < lines.size(); i++)
                for (int j = i + 1; j < lines.size(); j++)
                    otherLines |= Collections.disjoint(lines.get(i), lines.get(j));
            if (otherLines || members.stream().filter(k -> !reverse.contains(k)).count() > 1)
                indicate.addAll(members);
        }
        indicate.addAll(reverse);
        var lamps = project.lamps(signal);
        if (!alternate.isEmpty() && !lamps.containsAll(List.of("L1", "L2")))
            throw new IllegalArgumentException(
                    "开往 " + names(alternate) + " 需要双绿，实装灯位 " + lamps + " 缺少 L1 / L2");
        if (auto && lamps.stream().noneMatch(l -> l.startsWith("U")))
            throw new IllegalArgumentException("自动闭塞发车需要黄灯，实装灯位 " + lamps);
        if (indicate.size() > RouteIndicator.MAX_DIRECTIONS)
            throw new IllegalArgumentException("进路表示器最多区分七个方向");
        if (installed != SignalConfiguration.AUTO && Math.max(0, installed) != indicate.size())
            throw new IllegalArgumentException(
                    "进路表示器设置为 "
                            + Math.max(0, installed)
                            + " 方向，需 "
                            + indicate.size()
                            + " 方向 "
                            + names(indicate));
        boolean hasYellow = lamps.stream().anyMatch(l -> l.startsWith("U"));
        return new Display(
                four || (exits.isEmpty() && hasYellow) ? 4 : auto ? 3 : 2,
                alternate,
                reverse,
                indicate);
    }

    private String names(Collection<String> ids) {
        return String.join("、", ids.stream().map(project::name).toList());
    }
}
