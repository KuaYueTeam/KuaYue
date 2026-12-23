package cn.kycraft.kuayue.driving.data;

import static cn.kycraft.kuayue.driving.data.LkjData.*;

import cn.kycraft.kuayue.driving.data.LkjProjectEdits.*;

import java.nio.charset.StandardCharsets;
import java.util.*;

/** Native object identities and exact value identities for anonymous interval records. */
public final class LkjRecordIdentity {
    private LkjRecordIdentity() {}

    public static String of(Project project, UUID routeId, Row row) {
        if (row.index() < 0) return "";
        var route = project.route(routeId).orElseThrow();
        Object key =
                switch (row.kind()) {
                    case ROUTE -> route.id();
                    case STATION -> route.stations().get(row.index()).stationId();
                    case TRACK -> route.tracks().get(row.index()).id();
                    case SIGNAL -> route.signals().get(row.index()).id();
                    case BOUNDARY -> route.boundaries().get(row.index()).id();
                    case NEUTRAL -> route.neutralSections().get(row.index()).id();
                    case CURVE -> route.curves().get(row.index()).id();
                    case FACILITY -> route.facilities().get(row.index()).id();
                    case CORRECTION -> route.corrections().get(row.index()).id();
                    case CONNECTION -> route.connections().get(row.index()).id();
                    case CHOICE ->
                            route.connections()
                                    .get(row.index() / 10000)
                                    .choices()
                                    .get(row.index() % 10000)
                                    .id();
                    case COMBINATION -> {
                        var value = route.combinations().get(row.index());
                        String base =
                                value.switchSignalId()
                                        + "/"
                                        + value.branchChoiceId()
                                        + "/"
                                        + value.sidingChoiceId();
                        int occurrence = 0;
                        for (int i = 0; i < row.index(); i++) {
                            var prev = route.combinations().get(i);
                            if (Objects.equals(prev.switchSignalId(), value.switchSignalId())
                                    && Objects.equals(prev.branchChoiceId(), value.branchChoiceId())
                                    && Objects.equals(
                                            prev.sidingChoiceId(), value.sidingChoiceId())) {
                                occurrence++;
                            }
                        }
                        yield occurrence == 0 ? base : base + "#" + occurrence;
                    }
                    case BRANCH -> row.values().get(0) + "/" + row.values().get(1);
                    case MILEAGE, GRADE, LIMIT -> disambiguateInterval(route, row);
                };
        if (key instanceof UUID uuid) return uuid.toString();
        return UUID.nameUUIDFromBytes((row.kind() + "/" + key).getBytes(StandardCharsets.UTF_8))
                .toString();
    }

    private static String disambiguateInterval(Route route, Row row) {
        String base = String.join("\u001f", row.values());
        int occurrence = 0;
        switch (row.kind()) {
            case MILEAGE -> {
                var target = route.mileage().get(row.index());
                for (int i = 0; i < row.index(); i++) {
                    if (route.mileage().get(i).equals(target)) occurrence++;
                }
            }
            case GRADE -> {
                var target = route.grades().get(row.index());
                for (int i = 0; i < row.index(); i++) {
                    if (route.grades().get(i).equals(target)) occurrence++;
                }
            }
            case LIMIT -> {
                var target = route.limits().get(row.index());
                for (int i = 0; i < row.index(); i++) {
                    if (route.limits().get(i).equals(target)) occurrence++;
                }
            }
            default -> {}
        }
        return occurrence == 0 ? base : base + "\u001f#" + occurrence;
    }

    public static int resolve(Project project, UUID route, Kind kind, String identity) {
        if (identity.isEmpty()) return -1;
        var matches =
                LkjProjectEdits.rows(project, route).stream()
                        .filter(
                                row ->
                                        row.kind() == kind
                                                && of(project, route, row).equals(identity))
                        .toList();
        if (matches.size() != 1) throw new IllegalArgumentException("记录已变化或身份不唯一，请刷新后重试");
        return matches.getFirst().index();
    }
}
