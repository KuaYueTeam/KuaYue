package cn.kycraft.kuayue.interlocking.design;

import static cn.kycraft.kuayue.interlocking.design.LogicGraph.Value;

import cn.kycraft.kuayue.interlocking.signal.*;
import cn.kycraft.kuayue.interlocking.signal.circuit.*;
import cn.kycraft.kuayue.interlocking.signal.turnout.*;

import net.minecraft.nbt.CompoundTag;

import java.util.*;
import java.util.function.BiConsumer;

/**
 * Physical 6502 device I/O. Both field adapters share the same physical identity rules and
 * register their outputs with {@link FieldControl} before driving them.
 */
public final class InterlockingField {
    InterlockingField() {}
    static final String LOST = "信号线有些松动，请检查设备是否存在或连接是否紧密";

    final Set<String> changing = new HashSet<>(), flashing = new HashSet<>();
    final Map<String, LampFeed> feeds = new HashMap<>();
    final Map<String, Object> bound = new HashMap<>();
    final Map<String, Map<String, Integer>> brightness = new HashMap<>();
    final Set<String> missing = new HashSet<>();
    boolean lightChanged;

    static boolean ok(int percent) {
        return percent >= 30;
    }

    static int level(int old, boolean lit) {
        return lit ? Math.min(100, old + 15) : Math.max(0, old - 15);
    }

    boolean rebindKey(String key, Object value) {
        if (value == null) missing.add(key);
        else missing.remove(key);
        if (bound.get(key) != value) {
            if (bound.containsKey(key)) brightness.remove(key);
            reset(key);
            if (value != null) {
                bound.put(key, value);
                changing.add(key);
            }
            return true;
        }
        return false;
    }

    void clear(String key) {
        reset(key);
        missing.remove(key);
        brightness.remove(key);
    }

    void reset(String key) {
        changing.remove(key);
        flashing.remove(key);
        feeds.remove(key);
        // Only the field control connection may reset an output during transfer.
        bound.remove(key);
    }

    void restoreSignalSnapshot(
            String key, ObjectSchema schema, BiConsumer<String, Value> sink) {
        // No electrical contact survives a restart. In particular @I* is not a main lens.
        feeds.remove(key);
        changing.add(key);
        schema.signalFeedback(Set.of()).forEach((k, v) -> sink.accept(k, Value.OFF));
        for (int i = 0; i < RouteIndicator.LENSES; i++)
            sink.accept(RouteIndicator.feedback(i), Value.OFF);
    }

    /** A filament can break between ticks. Read the live circuit before solving the relays. */
    static boolean mainFilamentBroken(ConfiguredSignal signal, Map<String, String> command,
            int indicatorCount, int selected) {
        var faults = signal.filaments;
        for (var lamp : command.entrySet())
            if (!lamp.getValue().equals("灭") && faults.get(lamp.getKey()).mainBroken()) return true;
        int fixed = signal.configuration().indicator();
        if (fixed != SignalConfiguration.AUTO && fixed != indicatorCount) return false;
        int active = RouteIndicator.lit(RouteIndicator.directions(fixed, indicatorCount), selected);
        for (int i = 0; i < RouteIndicator.LENSES; i++)
            if ((active & 1 << i) != 0 && faults.get(RouteIndicator.lens(i)).mainBroken()) return true;
        return false;
    }

    void sampleSignal(
            String key,
            ConfiguredSignal signal,
            ObjectSchema schema,
            long now,
            boolean wired,
            Map<String, String> command,
            int indicatorCount,
            int selected,
            BiConsumer<String, Value> sink) {
        var feed = feeds.computeIfAbsent(key, k -> new LampFeed());
        var faults = signal.filaments;
        if (!changing.remove(key) && !flashing.contains(key) && feed.revision == faults.revision())
            return;
        feed.revision = faults.revision();
        boolean flashingYellow = false;
        flashing.remove(key);
        var levels = brightness.computeIfAbsent(key, x -> new LinkedHashMap<>());
        var activeCommand = wired ? command : Map.<String, String>of();
        var live = new HashSet<String>();
        for (var col : signal.configuration().columns())
            for (var lamp : col.lamps()) {
                String id = lamp.id();
                if (lamp.color() == SignalConfiguration.Color.K) continue;
                String mode = activeCommand.getOrDefault(id, "灭");
                var fault = faults.get(id);
                boolean requested = !mode.equals("灭");
                int old = levels.getOrDefault(id, 0);
                boolean pulse = lamp.flashing() || mode.equals("闪");
                if (pulse && requested && fault.available()) {
                    flashing.add(key);
                    if (id.startsWith("U")) flashingYellow = true;
                }
                int next = feed.step(id, now, old, requested, pulse, fault);
                if (next != old) {
                    levels.put(id, next);
                    lightChanged = true;
                }
                if (next > 0 && next < 100) changing.add(key);
                if (feed.feedback(id)) live.add(id);
            }
        int fixed = signal.configuration().indicator();
        int effectiveSelected =
                wired && (fixed == SignalConfiguration.AUTO || fixed == indicatorCount)
                        ? selected
                        : 0;
        // These white lenses never participate in the main head's B or opening feedback.
        int directions = RouteIndicator.directions(fixed, indicatorCount);
        if (stepIndicator(levels, directions, effectiveSelected, faults, feed, now)) {
            lightChanged = true;
            changing.add(key);
        }
        if (feed.settling()) changing.add(key);
        if (!levels.equals(signal.levels())) signal.levels(levels);
        if (wired) {
            var contacts = schema.provedAspect(live, flashingYellow, activeCommand);
            contacts.forEach((k, v) -> sink.accept(k, Value.of(v)));
            writeIndicatorFeedback(feed, sink);
        }
    }

    static void writeIndicatorFeedback(LampFeed feed, BiConsumer<String, Value> sink) {
        for (int i = 0; i < RouteIndicator.LENSES; i++)
            sink.accept(RouteIndicator.feedback(i), Value.of(feed.feedback(RouteIndicator.lens(i))));
    }

    static boolean stepIndicator(
            Map<String, Integer> levels, int count, int selected, Filaments faults, LampFeed feed, long now) {
        int mounted = RouteIndicator.mounted(count);
        int lit = RouteIndicator.lit(count, selected);
        boolean changed = false;
        for (int i = 0; i < RouteIndicator.LENSES; i++) {
            String id = RouteIndicator.lens(i);
            if ((mounted & (1 << i)) == 0) {
                feed.remove(id);
                changed |= levels.remove(id) != null;
                continue;
            }
            // A zero level identifies a fitted but extinguished lens, including at power-off.
            int old = levels.getOrDefault(id, 0);
            int next = feed.step(id, now, old, (lit & (1 << i)) != 0, false, faults.get(id));
            if (old != next || !levels.containsKey(id)) {
                levels.put(id, next);
                changed = true;
            }
        }
        return changed;
    }

    boolean proved(String key, String lens) {
        var feed = feeds.get(key);
        return feed != null && feed.feedback(lens);
    }

    Map<String, Integer> signalLevels(String key) {
        return bound.get(key) instanceof ConfiguredSignal signal ? signal.levels() : null;
    }

    static void readTrackFeedback(TrackCircuitSegment segment, BiConsumer<String, Value> sink) {
        boolean occupied = segment == null || segment.hasOccupied();
        Value valid = Value.of(segment != null && !segment.isAbnormal());
        sink.accept("占用", Value.of(occupied));
        sink.accept("空闲", Value.of(!occupied));
        sink.accept("接收有效", valid);
        sink.accept("有效", valid);
    }

    static void writeTrackCodes(TrackCircuitSegment segment, Map<String, String> codes) {
        segment.codes(codes);
    }

    /** Read the surveyed polarity while leaving the lock contacts untouched. */
    public static PointMachine.Contacts readPointFeedback(LogicalTurnout.Drive drive, boolean inverted) {
        return drive.motor.contacts(inverted);
    }

    /** Apply a command through the same installed motor for either kind of interlocking. */
    public static void writePointCommand(LogicalTurnout.Drive drive, boolean inverted, int mask) {
        drive.motor.command(drive.active() ? command(inverted, mask) : 0);
    }

    static int command(boolean inverted, int mask) {
        return PointMachine.orient(inverted, mask);
    }

    CompoundTag save() {
        var n = new CompoundTag();
        brightness.forEach(
                (key, levels) -> {
                    var t = new CompoundTag();
                    levels.forEach(t::putInt);
                    n.put(key, t);
                });
        return n;
    }

    void load(CompoundTag tag) {
        for (String key : tag.getAllKeys()) {
            var levels = new HashMap<String, Integer>();
            var t = tag.getCompound(key);
            for (String lamp : t.getAllKeys()) levels.put(lamp, t.getInt(lamp));
            brightness.put(key, levels);
        }
    }
}
