package cn.kycraft.kuayue.interlocking.cbi;

import cn.kycraft.kuayue.interlocking.signal.SignalFlash;
import cn.kycraft.kuayue.interlocking.design.FieldControl;
import cn.kycraft.kuayue.interlocking.design.FieldIndex;
import cn.kycraft.kuayue.interlocking.design.InterlockingField;
import cn.kycraft.kuayue.interlocking.design.LampFeed;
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
 * tracks report occupied without a valid shunt, points report {@link PointPosition#UNKNOWN}, and
 * signals report no lamp proof.
 */
public final class CbiField {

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
        for (var gate : table.blockGates().values())
            if (gate.profile().equipment().automatic() && gate.terminalId() != null)
                inputs.add(gate.terminalId().toString());
        for (var route : table.routes().values()) {
            locked.addAll(route.sections());
            if (!route.trainRoute() || !Set.of("上行", "下行").contains(route.direction())) continue;
            for (var section : route.sections())
                if (!route.trackCode().isEmpty() || plan.hooks().forDevice(section).trackCode() != null)
                    coded.add(section);
        }
    }

    private final Map<String, Object> bound = new HashMap<>();
    private final Set<String> missing = new HashSet<>();
    private final Map<String, LampFeed> feeds = new HashMap<>();
    boolean rescan = true;

    public Set<String> missing() {
        return Collections.unmodifiableSet(missing);
    }

    private String rejected;

    /** A repeated field output is reported to the operator without vetoing either machine. */
    public Optional<String> duplicate() {
        return control.duplicate();
    }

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
        for (var head : plan.table().signals().values())
            if (!head.indicationOnly()) next.drive(head.signalId());
        plan.table().points().keySet().forEach(next::drive);
        coded.forEach(next::drive);
        locked.forEach(next::protect);
        for (var gate : plan.table().blockGates().values()) {
            if (gate.terminalId() != null && gate.profile().equipment() == StationDesign.BlockEquipment.D64)
                next.blockBus(busContact(gate.gateId()), CbiPlant.blockBusKey(gate.gateId(), gate.terminalId()));
            if (gate.profile().equipment().automatic() && gate.terminalId() != null
                    && resolved.get(gate.terminalId().toString()) instanceof
                            cn.kycraft.kuayue.interlocking.signal.line.InterstationTerminal terminal
                    && gate.terminalId().equals(terminal.id))
                next.terminal(gate.terminalId().toString(), gate.terminalId());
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
            feeds.clear();
            missing.addAll(inputs);
            return;
        }
        var devices = next.resolved();
        // An unrelated rescan must not trip another signal or discard its contacts.
        for (var e : bound.entrySet()) {
            var id = e.getKey();
            if (devices.get(id) == e.getValue()) continue;
            if (e.getValue() instanceof TrackCircuitSegment) engine.invalidatePassageEvidence(id);
            if (e.getValue() instanceof ConfiguredSignal) {
                feeds.remove(id);
                engine.failSignalDrive(id);
            }
        }
        bound.clear();
        bound.putAll(devices);
        for (var key : inputs) if (!devices.containsKey(key)) missing.add(key);
    }

    void shutdown(CbiRuntimeEngine engine) {
        control.close();
        feeds.clear();
        bound.clear();
        engine.clearFieldInputs();
    }

    /** Sample bound devices into {@code engine} and withdraw field proofs on disconnection. */
    public void sampleInto(CbiRuntimeEngine engine, boolean frameConnected) {
        if (!frameConnected) {
            engine.clearFieldInputs();
            for (String id : engine.table().signals().keySet()) {
                if (bound.get(id) instanceof ConfiguredSignal signal
                        && control.canWrite(id, signal) && !signal.levels().isEmpty())
                    signal.levels(Map.of());
            }
            feeds.clear();
            return;
        }
        var table = engine.table();
        var sites = engine.plan().fieldSites();

        for (String secId : table.sections().keySet()) {
            Object obj = bound.get(secId);
            if (obj instanceof TrackCircuitSegment seg && !seg.isAbnormal()) {
                engine.setSectionOccupied(secId, seg.hasOccupied());
            } else {
                engine.setSectionAbnormal(secId);
            }
        }

        for (String forkId : table.points().keySet()) {
            Object obj = bound.get(forkId);
            if (obj instanceof LogicalTurnout.Drive drive && drive.active()) {
                var site = sites.get(forkId);
                boolean inverted = site != null && site.inverted();
                var contacts = InterlockingField.readPointFeedback(drive, inverted);
                var position = switch (contacts.position()) {
                    case NORMAL -> PointPosition.NORMAL;
                    case REVERSE -> PointPosition.REVERSE;
                    case UNKNOWN -> PointPosition.LOST;
                };
                engine.setPointFeedback(forkId, position, Value.ON, Value.of(contacts.locked()));
            } else {
                engine.setPointFeedback(forkId, PointPosition.UNKNOWN, Value.UNKNOWN);
            }
        }

        for (String sigId : table.signals().keySet()) {
            Object obj = bound.get(sigId);
            if (!(obj instanceof ConfiguredSignal signal) || !signal.installationValid()) {
                engine.setSignalFeedback(sigId, Set.of(), Value.UNKNOWN);
                continue;
            }
            var feed = table.signals().get(sigId).indicationOnly() ? control.detector(signal)
                    : control.canWrite(sigId, signal) ? feeds.computeIfAbsent(sigId, k -> new LampFeed()) : null;
            if (feed == null) {
                engine.setSignalFeedback(sigId, Set.of(), Value.UNKNOWN);
                continue;
            }
            var live = feed.provedLamps();
            live.removeIf(id -> id.startsWith("@") || !signal.filaments.get(id).available());
            if (table.signals().get(sigId).indicationOnly()) {
                engine.observeSignal(sigId, live, feed.flashingYellow(), feed.complete(live));
                continue;
            }
            engine.setSignalFeedback(sigId, live, Value.ON, feed.flashingYellow());
            if (engine.isSignalCommandedOpen(sigId)
                    && !canLightAll(signal.configuration(), signal.filaments,
                            lampTargets(table.signals().get(sigId).lamps(), engine.signalAspectCommand(sigId))))
                engine.failSignalDrive(sigId);
        }
    }

    private void driveSignals(CbiRuntimeEngine engine) {
        for (var head : engine.table().signals().values()) {
            String key = head.signalId();
            if (!(bound.get(key) instanceof ConfiguredSignal signal) || !signal.installationValid()
                    || !control.canWrite(key, signal)) continue;
            var feed = feeds.computeIfAbsent(key, k -> new LampFeed());
            var aspect = engine.signalAspectCommand(key);
            var desired = lampTargets(head.lamps(), aspect);
            if (engine.isSignalCommandedOpen(key)
                    && !canLightAll(signal.configuration(), signal.filaments, desired)) {
                engine.failSignalDrive(key);
                desired = lampTargets(head.lamps(), head.stopAspect());
            }
            var levels = new LinkedHashMap<String, Integer>();
            for (var col : signal.configuration().columns()) {
                for (var lamp : col.lamps()) {
                    if (lamp.color() == SignalConfiguration.Color.K) continue;
                    String id = lamp.id();
                    boolean pulse = lamp.flashing() || SignalFlash.pulses(aspect, id);
                    levels.put(id, feed.step(id, engine.tickCount(), signal.levels().getOrDefault(id, 0),
                            desired.contains(id), pulse, signal.filaments.get(id)));
                }
            }
            if (!levels.equals(signal.levels())) signal.levels(levels);
            control.publishDetector(key, signal, feed);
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
            // 1DQJ hold path. The track relay gates pickup only. A moving motor keeps
            // its physical direction until its own cut-out opens, even on a new shunt.
            if (drive.motor.motor()) mask = drive.motor.reversing() != inverted ? 2 : 1;
            mask |= mask == 0 && engine.isPointRouteLockRequested(forkId) ? 4 : 8;
            InterlockingField.writePointCommand(drive, inverted, mask);
        }
        if (frameConnected) driveSignals(engine);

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
            case "UUS" -> "UU";
            default -> "";
        };
        var targets = new LinkedHashSet<String>();
        for (int i = 0; i < colors.length(); i++) {
            String color = colors.substring(i, i + 1);
            if ("LU".equals(aspect) && color.equals("U") && installed.contains("U2")) {
                targets.add("U2");
                continue;
            }
            String lens = installed.stream()
                    .filter(id -> id.startsWith(color) && !targets.contains(id))
                    .findFirst().orElse(null);
            if (lens == null) return Set.of();
            targets.add(lens);
        }
        return targets;
    }
}
