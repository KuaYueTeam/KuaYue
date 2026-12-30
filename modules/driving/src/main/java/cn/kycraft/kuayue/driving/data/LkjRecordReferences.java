package cn.kycraft.kuayue.driving.data;

import static cn.kycraft.kuayue.driving.data.LkjData.*;
import static cn.kycraft.kuayue.driving.data.LkjRecordSchema.Reference.*;

import cn.kycraft.kuayue.driving.data.LkjProjectEdits.*;
import cn.kycraft.kuayue.driving.data.LkjRecordSchema.Reference;

import java.util.*;

/** Identity-based candidate queries. The view supplies localized descriptions. */
public final class LkjRecordReferences {
    private LkjRecordReferences() {}

    public record Option(String value, Reference type, String description) {}

    public static List<Option> query(
            Project project, UUID routeId, Row row, String fieldId, Map<String, String> values) {
        var route = project.route(routeId).orElse(null);
        if (route == null) return List.of();
        var reference = LkjRecordSchema.field(row.kind(), fieldId).reference();
        if (reference == STATION) {
            var options = new ArrayList<Option>();
            options.add(new Option("", STATION, ""));
            project.stations()
                    .forEach(
                            station ->
                                    options.add(new Option(station.id().toString(), STATION, "")));
            return List.copyOf(options);
        }
        if (reference == ROUTE)
            return project.routes().stream().filter(r -> project.journeyFor(r.id()).map(j -> !j.inactive()).orElse(true))
                    .map(target -> new Option(target.id().toString(), ROUTE, ""))
                    .toList();
        if (reference == CONNECTION) {
            var options = new ArrayList<Option>();
            for (int i = 0; i < route.connections().size(); i++) {
                var connection = route.connections().get(i);
                options.add(
                        new Option(
                                Integer.toString(i + 1),
                                CONNECTION,
                                connection.signalled()
                                        ? number(route, connection.previousSignalId())
                                                + " → "
                                                + (LkjStationTransfer.ahead(connection)
                                                        ? connection.choices().stream().filter(c -> !c.routeId().equals(route.id()))
                                                                .map(Choice::name).findFirst().orElse("出站")
                                                        : number(route, connection.switchSignalId()))
                                        : "跨线转移"));
            }
            return List.copyOf(options);
        }
        if (reference == BRANCH_CHOICE || reference == SIDING_CHOICE) {
            var wanted = reference == BRANCH_CHOICE ? ChoiceKind.BRANCH : ChoiceKind.SIDING;
            return route.connections().stream()
                    .filter(
                            c ->
                                    c.kind() == wanted
                                            && c.switchSignalId()
                                                    .toString()
                                                    .equals(values.get("switchSignal")))
                    .flatMap(c -> c.choices().stream())
                    .map(c -> new Option(c.id().toString(), reference, ""))
                    .toList();
        }
        if (reference == SIGNAL
                || reference == ENTRY_SIGNAL
                || reference == EXIT_SIGNAL
                || reference == STOCK_EXIT_SIGNAL) {
            var path =
                    reference == STOCK_EXIT_SIGNAL && row.index() >= 0
                            ? project.route(route.tracks().get(row.index()).pathRouteId())
                                    .orElse(route)
                            : route;
            return path.signals().stream()
                    .filter(signal -> signal.direction() == path.direction())
                    .filter(
                            signal ->
                                    row.kind() != Kind.TRACK
                                            || Objects.equals(
                                                    values.get("station"),
                                                    String.valueOf(signal.stationId())))
                    .filter(
                            signal ->
                                    reference != ENTRY_SIGNAL || signal.kind() == SignalKind.ENTRY)
                    .filter(
                            signal ->
                                    reference != EXIT_SIGNAL && reference != STOCK_EXIT_SIGNAL
                                            || signal.kind() == SignalKind.EXIT)
                    .map(signal -> new Option(signal.id().toString(), SIGNAL, ""))
                    .toList();
        }
        return List.of();
    }

    private static String number(Route route, UUID id) {
        if (id == null) return "—";
        return route.signals().stream()
                .filter(signal -> signal.id().equals(id))
                .map(Signal::number)
                .findFirst()
                .orElse(id.toString());
    }
}
