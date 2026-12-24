package cn.kycraft.kuayue.interlocking.design;

import static cn.kycraft.kuayue.interlocking.design.LogicGraph.Value;

import cn.kycraft.kuayue.interlocking.signal.*;
import cn.kycraft.kuayue.interlocking.signal.circuit.*;
import cn.kycraft.kuayue.interlocking.signal.turnout.*;

import net.minecraft.nbt.CompoundTag;

import java.util.*;

/** Thin 6502 adapter delegating physical resolution and output control to the field circuit. */
final class RelayField {
    static final String LOST = InterlockingField.LOST;
    private final RelayPlant plant;
    private final RelayRuntime sim;
    private final RelayPlan p;
    final InterlockingField core = new InterlockingField();
    final Map<String, Object> bound = core.bound;
    final Set<String> missing = core.missing;
    final FieldControl.Connection control;
    private final Set<String> lampOutputs, pointOutputs = new HashSet<>(), codeOutputs = new HashSet<>();
    private final Set<String> protectedSections = new HashSet<>();
    boolean rescan = true, lightChanged;

    RelayField(RelayPlant plant) {
        this.plant = plant;
        sim = plant.sim;
        p = plant.plan;
        control = new FieldControl.Connection(FieldControl.Kind.RELAY, plant.id, this::apply);
        lampOutputs = new HashSet<>(p.indicators.keySet());
        for (var winding : p.outputs.values()) {
            String owner = winding.page().owner();
            switch (winding.out().op()) {
                case LAMP -> lampOutputs.add(owner);
                case POINTS -> pointOutputs.add(owner);
                case CODE -> codeOutputs.addAll(p.recipients.getOrDefault(owner, List.of()));
                default -> {}
            }
        }
        for (var section : p.indications.sections()) {
            if (section.lockedPage() != null || section.unlockingPage() != null)
                protectedSections.add(section.sectionId());
        }
    }

    static boolean ok(int percent) {
        return InterlockingField.ok(percent);
    }

    static int level(int old, boolean lit) {
        return InterlockingField.level(old, lit);
    }

    FieldControl.Proposal proposal(FieldIndex index, Collection<String> keys) {
        var resolved = new LinkedHashMap<String, Object>();
        for (String key : keys) {
            Object value = FieldIndex.resolve(key, p.sites.get(key), p.sites::get, index);
            if (value != null) resolved.put(key, value);
        }
        return proposal(resolved, keys);
    }

    FieldControl.Proposal proposal(Map<String, Object> resolved, Collection<String> keys) {
        var next = control.propose(resolved);

        for (var entry : resolved.entrySet()) {
            String key = entry.getKey();
            Object value = entry.getValue();
            if (value instanceof ConfiguredSignal && lampOutputs.contains(key)
                    || value instanceof LogicalTurnout.Drive && pointOutputs.contains(key)
                    || value instanceof TrackCircuitSegment && codeOutputs.contains(key)) {
                next.drive(key);
            }
        }

        // The interval sends JG/LQ, the station sends ASP/DIR. They can use the same terminal.
        var contacts = new LinkedHashSet<String>();
        for (var write : p.externalWrites) {
            if (!write.terminalDevice().isEmpty() && !keys.contains(write.terminalDevice())) continue;
            var contact = outputContact(write);
            if (contact == null || !contacts.add(contact)) continue;
            var local = write.channel().local();
            if (local != null && contact.equals(write.terminalDevice()))
                next.terminal(contact, local.terminalId());
            else next.blockBus(contact, contact);
        }
        protectedSections.forEach(next::protect);
        return next;
    }

    static String outputContact(RelayPlan.ExternalWrite write) {
        var channel = write.channel();
        var local = channel.local();
        if (local == null) return FieldControl.blockDrive(channel);
        if (local.terminalId().toString().equals(write.terminalDevice())) return write.terminalDevice();
        if (LinePorts.JG_PORTS.contains(local.port()) || LinePorts.LQ_PORTS.contains(local.port()))
            return local.terminalId() + "/" + local.port();
        return null;
    }

    private void apply(FieldControl.Proposal next) {
        rescan = false;
        if (control.conflict().isPresent()) {
            plant.dropFieldCommands();
            core.brightness.clear();
            for (String key : List.copyOf(bound.keySet())) core.reset(key);
            for (String key : plant.bindings.keySet()) {
                missing.add(key);
                sim.clearOwnerInputs(key);
            }
            sim.lamps.clear();
            sim.codes.clear();
            sim.points.clear();
            sim.outputs.clear();
            sim.selections.clear();
            sim.departures.clear();
            sim.panel.clear();
            sim.ringing.clear();
            sim.up.clear();
            sim.wake();
            plant.refresh = true;
            return;
        }
        var resolved = next.resolved();
        for (String key : List.copyOf(bound.keySet())) {
            if (!plant.bindings.containsKey(key)) {
                core.reset(key);
                sim.clearOwnerInputs(key);
            }
        }
        for (String key : plant.bindings.keySet()) {
            if (core.rebindKey(key, resolved.get(key))) {
                sim.clearOwnerInputs(key);
                sim.wake();
            }
        }
        plant.refresh = true;
    }

    void rebind(FieldIndex index, FieldControl network) {
        var next = proposal(index, plant.bindings.keySet());
        network.reconcile(List.of(next));
    }

    void clear(String key) {
        for (var write : p.externalWrites) {
            if (key.equals(write.terminalDevice())) {
                var contact = outputContact(write);
                if (contact != null) control.disconnect(contact);
            }
        }
        control.disconnect(key);
        core.clear(key);
    }

    private void sampleSignal(
            String key, ConfiguredSignal signal, long now, boolean wired, boolean updateLamps) {
        if (!control.canWrite(key, signal)) {
            // A feedback-only signal has no lamp authority. Unknown input is safer than
            // presenting another machine's display as proof of this machine's route.
            sim.clearOwnerInputs(key);
            return;
        }
        if (!updateLamps) {
            if (wired) {
                core.restoreSignalSnapshot(
                        key, p.schemas.get(key), (k, v) -> sim.input(key, k, v));
            }
            return;
        }
        int count = sim.plan.indicators.getOrDefault(key, List.of()).size();
        int selected = wired ? sim.selections.getOrDefault(key, 0) : 0;
        var command = wired ? sim.lamps.getOrDefault(key, Map.of()) : Map.<String, String>of();
        core.lightChanged = lightChanged;
        core.sampleSignal(
                key,
                signal,
                p.schemas.get(key),
                now,
                wired,
                command,
                count,
                selected,
                (k, v) -> sim.input(key, k, v));
        lightChanged = core.lightChanged;
    }

    boolean proved(String key, String lens, int level) {
        return core.proved(key, lens, level);
    }

    Map<String, Integer> signalLevels(String key) {
        return core.signalLevels(key);
    }

    static void feedbackIndicator(RelayRuntime sim, String key, Map<String, Integer> levels) {
        InterlockingField.writeIndicatorFeedback(levels, (k, v) -> sim.input(key, k, v));
    }

    static boolean stepIndicator(Map<String, Integer> levels, int count, int selected) {
        return InterlockingField.stepIndicator(levels, count, selected);
    }

    static boolean stepIndicator(
            Map<String, Integer> levels, int count, int selected, Filaments faults) {
        return InterlockingField.stepIndicator(levels, count, selected, faults);
    }

    void sample(long now) {
        sample(now, true);
    }

    void sampleSignals(long now) {
        bound.forEach(
                (key, endpoint) -> {
                    if (endpoint instanceof ConfiguredSignal s) {
                        core.changing.add(key);
                        sampleSignal(key, s, now, sim.endpoints.containsKey(key), true);
                    }
                });
    }

    private boolean configurationMatches(String key, ConfiguredSignal signal) {
        var site = p.sites.get(key);
        var gate = site == null ? null : site.gate();
        return gate == null
                || gate.configuration() == null
                || gate.configuration().equals(signal.configuration());
    }

    void sample(long now, boolean updateLamps) {
        lightChanged = false;
        core.lightChanged = false;
        List<String> mismatchedSignals = null;
        for (var entry : bound.entrySet()) {
            String key = entry.getKey();
            Object endpoint = entry.getValue();
            boolean wired = sim.endpoints.containsKey(key);
            if (endpoint instanceof LogicalTurnout.Drive t && !t.active()) {
                if (control.canWrite(key, t)) t.motor.command(0);
                sim.clearOwnerInputs(key);
                sim.wake();
                missing.add(key);
                rescan = true;
                continue;
            }
            if (endpoint instanceof ConfiguredSignal s) {
                if (!configurationMatches(key, s)) {
                    if (mismatchedSignals == null) mismatchedSignals = new ArrayList<>();
                    mismatchedSignals.add(key);
                    continue;
                }
                sampleSignal(key, s, now, wired, updateLamps);
            }
            if (!wired) {
                if (endpoint instanceof LogicalTurnout.Drive t && control.canWrite(key, t))
                    t.motor.command(0);
                continue;
            }
            if (endpoint instanceof TrackCircuitSegment t) {
                boolean occupied = InterlockingField.readTrackOccupied(t);
                sim.input(key, "占用", Value.of(occupied));
                sim.input(key, "空闲", Value.of(!occupied));
                sim.input(key, "接收有效", Value.ON);
                sim.input(key, "有效", Value.ON);
            }
            if (endpoint instanceof LogicalTurnout.Drive t) {
                boolean flip = p.sites.get(key).inverted();
                InterlockingField.readPointFeedback(
                        t, flip, (pin, state) -> sim.input(key, pin, Value.of(state)));
            }
        }
        if (mismatchedSignals != null) {
            for (String key : mismatchedSignals) {
                control.disconnect(key);
                core.reset(key);
                core.brightness.remove(key);
                sim.clearOwnerInputs(key);
                sim.wake();
                missing.add(key);
                rescan = true;
                lightChanged = true;
            }
        }
    }

    static String swap(String pin) {
        return InterlockingField.swap(pin);
    }

    static int command(InterlockingProject p, String key, int mask) {
        return InterlockingField.command(p.inverted(key), mask);
    }

    void publish() {
        bound.forEach(
                (key, endpoint) -> {
                    if (endpoint instanceof ConfiguredSignal && control.canWrite(key, endpoint))
                        core.changing.add(key);
                    if (endpoint instanceof TrackCircuitSegment t && control.canWrite(key, t))
                        InterlockingField.writeTrackCodes(
                                t,
                                sim.endpoints.containsKey(key)
                                        ? sim.codes.getOrDefault(key, Map.of())
                                        : Map.of());
                    if (endpoint instanceof LogicalTurnout.Drive t && control.canWrite(key, t)) {
                        InterlockingField.writePointCommand(
                                t,
                                p.sites.get(key).inverted(),
                                sim.endpoints.containsKey(key)
                                        ? sim.points.getOrDefault(key, 0)
                                        : 0);
                    }
                });
    }

    CompoundTag save() {
        return core.save();
    }

    void load(CompoundTag tag) {
        core.load(tag);
    }
}
