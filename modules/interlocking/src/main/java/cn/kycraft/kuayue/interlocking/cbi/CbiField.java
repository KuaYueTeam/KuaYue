package cn.kycraft.kuayue.interlocking.cbi;

import cn.kycraft.kuayue.interlocking.design.FieldControl;
import cn.kycraft.kuayue.interlocking.design.FieldIndex;
import cn.kycraft.kuayue.interlocking.design.LogicGraph.Value;
import cn.kycraft.kuayue.interlocking.design.StationTelemetry.PointPosition;
import cn.kycraft.kuayue.interlocking.design.StationDesign;
import cn.kycraft.kuayue.interlocking.signal.ConfiguredSignal;
import cn.kycraft.kuayue.interlocking.signal.Filaments;
import cn.kycraft.kuayue.interlocking.signal.SignalConfiguration;
import cn.kycraft.kuayue.interlocking.signal.circuit.TrackCircuitSegment;
import cn.kycraft.kuayue.interlocking.signal.turnout.LogicalTurnout;

import java.util.*;

/**
 * Plan B direct field I/O adapter for pure CBI: resolves physical tracks, turnouts, signals,
 * insulators, and terminals directly using public Create/signal APIs with no separate acquisition
 * cabinet.
 *
 * <p>Fail-safe contract: when no {@code distribution_frame} is connected or a device is missing,
 * tracks report {@link Value#UNKNOWN} (red band), points report {@link PointPosition#UNKNOWN}, and
 * signals report no lamp proof.
 */
public final class CbiField {
    private static final int LAMP_PROVED_PERCENT = 30;

    final FieldControl.Connection control;
    private final Set<String> inputs = new LinkedHashSet<>();
    private final Set<String> coded = new LinkedHashSet<>();
    private final Set<String> locked = new LinkedHashSet<>();

    CbiField(UUID id, CbiRuntimeEngine engine) {
        var plan = engine.plan();
        control = new FieldControl.Connection(FieldControl.Kind.CBI, id, next -> apply(next, engine));
        var table = plan.table();
        inputs.addAll(table.signals().keySet());
        inputs.addAll(table.points().keySet());
        inputs.addAll(table.sections().keySet());
        for (var route : table.routes().values()) {
            locked.addAll(route.sections());
            if (route.trainRoute() && !route.trackCode().isEmpty()
                    && ("上行".equals(route.direction()) || "下行".equals(route.direction())))
                coded.addAll(route.sections());
        }
    }

    private final Map<String, Object> bound = new HashMap<>();
    private final Set<String> missing = new HashSet<>();
    private final Map<String, Map<String, Integer>> brightness = new HashMap<>();
    boolean rescan = true;

    public Set<String> missing() {
        return Collections.unmodifiableSet(missing);
    }

    private String rejected;

    public Optional<String> conflict() {
        return rejected == null ? control.conflict() : Optional.of(rejected);
    }

    void reject(String key) {
        rejected = key;
    }

    FieldControl.Proposal proposal(CbiPlan plan, FieldIndex index) {
        var resolved = new LinkedHashMap<String, Object>();
        for (var key : inputs) {
            var device = FieldIndex.resolve(key, plan.fieldSites().get(key), plan.fieldSites()::get, index);
            if (device != null) resolved.put(key, device);
        }
        return proposal(plan, resolved);
    }

    FieldControl.Proposal proposal(CbiPlan plan, Map<String, Object> resolved) {
        var next = control.propose(resolved);
        // All local heads receive a stop command when idle. All operable points receive lock bits.
        plan.table().signals().keySet().forEach(next::drive);
        plan.table().points().keySet().forEach(next::drive);
        coded.forEach(next::drive);
        locked.forEach(next::protect);
        for (var gate : plan.table().blockGates().values()) {
            if (gate.terminalId() != null && gate.profile().equipment() == StationDesign.BlockEquipment.D64)
                next.blockBus(busContact(gate.gateId()), CbiPlant.blockBusKey(gate.gateId(), gate.terminalId()));
        }
        return next;
    }

    static String label(CbiPlan plan, String key) {
        var table = plan.table();
        if (table.signals().containsKey(key)) return "信号机 " + table.signals().get(key).name();
        if (table.points().containsKey(key)) return "道岔 " + table.points().get(key).name();
        if (table.sections().containsKey(key)) return "区段 " + table.sections().get(key).name();
        for (var gate : table.blockGates().values())
            if (busContact(gate.gateId()).equals(key)) return "闭塞柜 " + gate.name();
        return key;
    }

    static String busContact(String gate) {
        return "64D/" + gate;
    }

    private void apply(FieldControl.Proposal next, CbiRuntimeEngine engine) {
        rescan = false;
        missing.clear();
        if (!control.granted()) {
            engine.clearFieldInputs();
            bound.clear();
            brightness.clear();
            missing.addAll(inputs);
            return;
        }
        var devices = next.resolved();
        if (!bound.isEmpty() && (devices.size() != bound.size()
                || bound.entrySet().stream().anyMatch(e -> devices.get(e.getKey()) != e.getValue()))) {
            // Do not apply a previously proved command to replacement hardware.
            engine.clearFieldInputs();
            brightness.clear();
        }
        bound.clear();
        bound.putAll(devices);
        for (var key : inputs) if (!devices.containsKey(key)) missing.add(key);
    }

    void shutdown(CbiRuntimeEngine engine) {
        control.close();
        brightness.clear();
        bound.clear();
        engine.clearFieldInputs();
    }

    /** Sample all bound devices into {@code engine}; fail-safe UNKNOWN when frame is disconnected. */
    public void sampleInto(CbiRuntimeEngine engine, boolean frameConnected) {
        if (!frameConnected) {
            engine.clearFieldInputs();
            for (String id : engine.table().signals().keySet()) {
                if (bound.get(id) instanceof ConfiguredSignal signal
                        && control.canWrite(id, signal) && !signal.levels().isEmpty())
                    signal.levels(Map.of());
            }
            brightness.clear();
            return;
        }
        var table = engine.table();
        var sites = engine.plan().fieldSites();

        for (String secId : table.sections().keySet()) {
            Object obj = bound.get(secId);
            if (obj instanceof TrackCircuitSegment seg) {
                engine.setSectionOccupied(secId, seg.hasOccupied());
            } else {
                engine.setSectionOccupied(secId, Value.UNKNOWN);
            }
        }

        for (String forkId : table.points().keySet()) {
            Object obj = bound.get(forkId);
            if (obj instanceof LogicalTurnout.Drive drive && drive.active()) {
                var site = sites.get(forkId);
                boolean inverted = site != null && site.inverted();
                boolean[] states = new boolean[3]; // 0=normal, 1=reverse, 2=valid
                drive.motor.feedback(
                        (pin, on) -> {
                            String effective = inverted ? swap(pin) : pin;
                            switch (effective) {
                                case "定位表示" -> states[0] = on;
                                case "反位表示" -> states[1] = on;
                                case "反馈有效" -> states[2] = on;
                                default -> {}
                            }
                        });
                if (!states[2] || states[0] == states[1]) {
                    engine.setPointFeedback(forkId, PointPosition.LOST, Value.of(states[2]));
                } else {
                    engine.setPointFeedback(
                            forkId,
                            states[0] ? PointPosition.NORMAL : PointPosition.REVERSE,
                            Value.ON);
                }
            } else {
                engine.setPointFeedback(forkId, PointPosition.UNKNOWN, Value.UNKNOWN);
            }
        }

        for (String sigId : table.signals().keySet()) {
            Object obj = bound.get(sigId);
            if (obj instanceof ConfiguredSignal signal && control.canWrite(sigId, signal)) {
                var levels = brightness.computeIfAbsent(sigId, k -> new LinkedHashMap<>());
                String aspect = engine.signalAspectCommand(sigId);
                var lit = new TreeSet<String>();
                var entry = table.signals().get(sigId);
                var desired = lampTargets(entry.lamps(), aspect);
                if (engine.isSignalCommandedOpen(sigId)
                        && !canLightAll(signal.configuration(), signal.filaments, desired)) {
                    engine.failSignalDrive(sigId);
                    desired = lampTargets(entry.lamps(), CbiRuntimeEngine.stopAspectFor(entry.kind()));
                }
                for (var col : signal.configuration().columns()) {
                    for (var lamp : col.lamps()) {
                        if (lamp.color() == SignalConfiguration.Color.K) continue;
                        String id = lamp.id();
                        int old = levels.getOrDefault(id, 0);
                        int next = desired.contains(id) ? Math.min(100, old + 15) : Math.max(0, old - 15);
                        if (!signal.filaments.get(id).available()) next = 0;
                        levels.put(id, next);
                        if (next >= LAMP_PROVED_PERCENT) lit.add(id);
                    }
                }
                if (!levels.equals(signal.levels())) signal.levels(levels);
                engine.setSignalFeedback(sigId, lit, Value.ON);
            } else {
                engine.setSignalFeedback(sigId, Set.of(), Value.UNKNOWN);
            }
        }
    }

    /** Push engine drive/code commands back to field devices (safe idle when frame is disconnected). */
    public void publishFrom(CbiRuntimeEngine engine, boolean frameConnected) {
        var sites = engine.plan().fieldSites();
        for (String forkId : engine.table().points().keySet()) {
            Object obj = bound.get(forkId);
            if (!(obj instanceof LogicalTurnout.Drive drive) || !control.canWrite(forkId, drive)) continue;
            if (!frameConnected || !drive.active()) {
                drive.motor.command(0);
                continue;
            }
            var site = sites.get(forkId);
            boolean inverted = site != null && site.inverted();
            int mask =
                    switch (engine.pointCommand(forkId)) {
                        case NORMAL -> 1;
                        case REVERSE -> 2;
                        case HOLD -> 0;
                    };
            if (inverted) mask = (mask & 12) | ((mask & 1) << 1) | ((mask & 2) >> 1);
            // PointMachine bits 0/1 command motion, bits 2/3 set/release the route lock.
            // Never swap the lock bits when the surveyed point polarity is inverted.
            mask |= engine.isPointRouteLockRequested(forkId) ? 4 : 8;
            drive.motor.command(mask);
        }

        for (String secId : coded) {
            Object obj = bound.get(secId);
            if (!(obj instanceof TrackCircuitSegment seg) || !control.canWrite(secId, seg)) continue;
            seg.codes(frameConnected ? engine.trackCodes(secId) : Map.of());
        }
    }

    static boolean canLightAll(SignalConfiguration layout, Filaments filaments, Set<String> desired) {
        if (desired.isEmpty()) return false;
        for (String id : desired) {
            if (!filaments.get(id).available()) return false;
            boolean present = false;
            for (var col : layout.columns()) {
                for (var lamp : col.lamps()) {
                    if (lamp.id().equals(id)) present = true;
                }
            }
            if (!present) return false;
        }
        return true;
    }

    /** Resolve a complete aspect against the installed, possibly numbered, lenses. */
    static Set<String> lampTargets(List<String> installed, String aspect) {
        if (aspect == null) return Set.of();
        String colors = switch (aspect) {
            case "H", "A", "B", "L", "U", "UU", "LU", "LL", "HB" -> aspect;
            default -> "";
        };
        var targets = new LinkedHashSet<String>();
        for (int i = 0; i < colors.length(); i++) {
            String color = colors.substring(i, i + 1);
            String lens = installed.stream()
                    .filter(id -> id.startsWith(color) && !targets.contains(id))
                    .findFirst().orElse(null);
            if (lens == null) return Set.of();
            targets.add(lens);
        }
        return targets;
    }

    private static String swap(String pin) {
        return switch (pin) {
            case "定位表示" -> "反位表示";
            case "反位表示" -> "定位表示";
            default -> pin;
        };
    }
}
