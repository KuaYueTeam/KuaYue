package cn.kycraft.kuayue.interlocking.design;

import cn.kycraft.kuayue.interlocking.signal.RouteIndicator;
import cn.kycraft.kuayue.interlocking.survey.SurveyRails.SignalKind;

import net.minecraft.server.level.ServerLevel;

import java.util.*;

/** Read on the server thread. No polling tickets and no references to mutable plant data escape. */
public final class RelayDispatch {
    private RelayDispatch() {}

    public record Station(
            UUID installation,
            UUID sheet,
            UUID stationId,
            String name,
            String drawing,
            List<Signal> signals) {
        public Station {
            signals = List.copyOf(signals);
        }
    }

    public enum Status {
        UNBOUND,
        MISSING,
        DISCONNECTED,
        FAULT,
        DARK,
        CLOSED,
        GUIDE,
        SHUNT,
        CONFLICT,
        PENDING,
        OPEN
    }

    public record Outlet(String id, String number, int whiteMask) {}

    /**
     * Bits are in RouteIndicator.lens order. An outlet with mask zero is a proved unlit direction.
     */
    public record Signal(
            String id,
            String number,
            SignalKind kind,
            Status status,
            List<String> main,
            List<Outlet> outlets,
            Optional<Outlet> selected,
            int mounted,
            int lit) {
        public Signal {
            main = List.copyOf(main);
            outlets = List.copyOf(outlets);
        }
    }

    public static List<Station> stations(ServerLevel level) {
        var result = new ArrayList<Station>();
        for (var plant : RelayWorld.get(level).plants.values()) {
            if (plant.units.isEmpty()) continue;
            var project = plant.plan;
            Map<String, List<Signal>> bySheet = new LinkedHashMap<>();
            for (var id : plant.plan.terminals) {
                if (project.sites.get(id).gate() == null) continue;
                var sheet = project.sites.get(id).device().area();
                bySheet.computeIfAbsent(sheet, ignored -> new ArrayList<>())
                        .add(sample(plant, id, plant.field.signalLevels(id)));
            }
            for (var sheet : project.sheets) {
                var signals = bySheet.get(sheet.id().toString());
                if (signals == null) continue;
                signals.sort(Comparator.comparing(Signal::number));
                result.add(
                        new Station(
                                plant.id,
                                sheet.id(),
                                sheet.stationId(),
                                sheet.name(),
                                plant.name,
                                signals));
            }
        }
        return List.copyOf(result);
    }

    private static String number(RelayPlan p, String id) {
        String number = p.sites.get(id).gate().number();
        return number.isBlank() ? p.name(id) : number;
    }

    static Signal sample(RelayPlant plant, String id, Map<String, Integer> levels) {
        var p = plant.plan;
        var sim = plant.sim;
        var display = plant.plan.departures.getOrDefault(id, DepartureDisplay.EMPTY);
        var exits = new ArrayList<Outlet>();
        for (var e : display.exits().entrySet()) {
            String target = e.getValue();
            exits.add(
                    new Outlet(
                            target,
                            number(p, target),
                            RouteIndicator.lit(
                                    display.directions(), display.selection(e.getKey()))));
        }
        Status loss = null;
        if (!plant.bindings.containsKey(id)) loss = Status.UNBOUND;
        else if (levels == null || plant.field.missing.contains(id)) loss = Status.MISSING;
        else if (!sim.endpoints.containsKey(id)) loss = Status.DISCONNECTED;
        else if (!sim.fault.isEmpty()) loss = Status.FAULT;
        var gate = p.sites.get(id).gate();
        if (loss != null)
            return new Signal(
                    id, number(p, id), gate.kind(), loss, List.of(), exits, Optional.empty(), 0, 0);

        var main =
                p.schemas.get(id).lamps().stream()
                        .filter(k -> RelayField.ok(levels.getOrDefault(k, 0)))
                        .toList();
        int lit = 0;
        for (int i = 0; i < RouteIndicator.LENSES; i++)
            if (RelayField.ok(levels.getOrDefault(RouteIndicator.lens(i), 0))) lit |= 1 << i;
        var pick = sim.departures.getOrDefault(id, DepartureDisplay.Selection.NONE);
        var outlet = exits.stream().filter(e -> e.id().equals(pick.outlet())).findFirst();
        Status status;
        // main lists instantaneous light levels. A proved flashing aspect retains its
        // indication during the planned dark half, but never invents a first proof.
        var proved =
                p.schemas.get(id).lamps().stream()
                        .filter(k -> plant.field.proved(id, k, levels.getOrDefault(k, 0)))
                        .toList();
        var command = sim.lamps.get(id);
        boolean full = command != null && LampFeed.matches(command, proved);
        boolean white = proved.stream().anyMatch(k -> k.startsWith("B"));
        boolean red = proved.stream().anyMatch(k -> k.startsWith("H"));
        if (proved.isEmpty()) status = Status.DARK;
        else if (gate.kind() == SignalKind.ENTRY && red && white && full && proved.size() == 2)
            status = Status.GUIDE;
        else if (red || proved.stream().anyMatch(k -> k.startsWith("A"))) status = Status.CLOSED;
        else if (!full) {
            status = Status.PENDING;
            outlet = Optional.empty();
        } else if (white) status = Status.SHUNT;
        else if (pick.conflict()) status = Status.CONFLICT;
        else if (!exits.isEmpty() && (outlet.isEmpty() || outlet.get().whiteMask() != lit))
            status = Status.PENDING;
        else status = Status.OPEN;
        if (status != Status.OPEN && status != Status.PENDING) outlet = Optional.empty();
        return new Signal(
                id,
                number(p, id),
                gate.kind(),
                status,
                main,
                exits,
                outlet,
                RouteIndicator.fitted(levels),
                lit);
    }
}
