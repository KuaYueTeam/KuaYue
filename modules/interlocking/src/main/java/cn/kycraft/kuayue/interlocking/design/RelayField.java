package cn.kycraft.kuayue.interlocking.design;

import static cn.kycraft.kuayue.interlocking.design.LogicGraph.Value;

import cn.kycraft.kuayue.interlocking.signal.*;
import cn.kycraft.kuayue.interlocking.signal.circuit.*;
import cn.kycraft.kuayue.interlocking.signal.turnout.*;

import net.minecraft.nbt.CompoundTag;

import java.util.*;

/** Thin 6502 adapter delegating physical world resolution and field I/O to {@link InterlockingField}. */
final class RelayField {
    static final String LOST = InterlockingField.LOST;
    private final RelayPlant plant;
    private final RelayRuntime sim;
    private final RelayPlan p;
    final InterlockingField core = new InterlockingField();
    final Map<String, Object> bound = core.bound;
    final Set<String> missing = core.missing;
    boolean rescan = true, lightChanged;

    RelayField(RelayPlant plant) {
        this.plant = plant;
        sim = plant.sim;
        p = plant.plan;
    }

    static boolean ok(int percent) {
        return InterlockingField.ok(percent);
    }

    static int level(int old, boolean lit) {
        return InterlockingField.level(old, lit);
    }

    static final class Index extends InterlockingField.Index {
        Index(String dimension) {
            super(dimension);
        }
    }

    @org.jetbrains.annotations.Nullable
    UUID resolvePhysicalId(String key, Index index) {
        return physicalId(InterlockingField.resolve(key, p.sites.get(key), p.sites::get, index));
    }

    @org.jetbrains.annotations.Nullable
    static UUID physicalId(Object obj) {
        return InterlockingField.physicalId(obj);
    }

    Set<UUID> boundPhysicalIds() {
        return core.boundPhysicalIds();
    }

    void rebind(Index index) {
        rescan = false;
        core.rescan = false;
        for (String key : plant.bindings.keySet()) {
            Object value = InterlockingField.resolve(key, p.sites.get(key), p.sites::get, index);
            if (core.rebindKey(key, value)) {
                sim.clearOwnerInputs(key);
                sim.wake();
            }
        }
    }

    void clear(String key) {
        core.clear(key);
    }

    private void sampleSignal(
            String key, ConfiguredSignal signal, long now, boolean wired, boolean updateLamps) {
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
                t.motor.command(0);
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
                if (endpoint instanceof LogicalTurnout.Drive t) t.motor.command(0);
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
                    if (endpoint instanceof ConfiguredSignal) core.changing.add(key);
                    if (endpoint instanceof TrackCircuitSegment t)
                        InterlockingField.writeTrackCodes(
                                t,
                                sim.endpoints.containsKey(key)
                                        ? sim.codes.getOrDefault(key, Map.of())
                                        : Map.of());
                    if (endpoint instanceof LogicalTurnout.Drive t) {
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
