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
                        yield value.switchSignalId()
                                + "/"
                                + value.branchChoiceId()
                                + "/"
                                + value.sidingChoiceId();
                    }
                    case BRANCH -> row.values().get(0) + "/" + row.values().get(1);
                    case MILEAGE, GRADE, LIMIT -> String.join("\u001f", row.values());
                };
        if (key instanceof UUID uuid) return uuid.toString();
        return UUID.nameUUIDFromBytes((row.kind() + "/" + key).getBytes(StandardCharsets.UTF_8))
                .toString();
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
