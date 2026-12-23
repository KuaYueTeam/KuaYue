package cn.kycraft.kuayue.interlocking.design;

import static cn.kycraft.kuayue.interlocking.design.LogicGraph.*;

import cn.kycraft.kuayue.interlocking.signal.Filaments;
import cn.kycraft.kuayue.interlocking.signal.RouteIndicator;
import cn.kycraft.kuayue.interlocking.signal.turnout.PointMachine;
import cn.kycraft.kuayue.interlocking.signal.turnout.SwitchGeometry;

import java.util.*;
import java.util.concurrent.ConcurrentHashMap;

/** Offline field equipment. Sample all commands before writing any feedback for the next frame. */
final class TrialField {
    private final Map<String, PointMachine> motors = new LinkedHashMap<>();
    private final Map<String, Head> heads = new LinkedHashMap<>();
    private final Set<String> manual = ConcurrentHashMap.newKeySet();
    private final Map<String, Integer> commands = new LinkedHashMap<>();
    private final Map<String, Map<String, String>> lamps = new LinkedHashMap<>();
    private final Map<String, Integer> selections = new HashMap<>();
    private volatile Map<String, Integer> publishedCommands = Map.of();
    private volatile Map<String, Map<String, String>> publishedLamps = Map.of();
    private long clock;

    private static final class Head {
        final LampFeed feed = new LampFeed();
        final Map<String, Integer> levels = new HashMap<>();
        final Set<String> pulse = new HashSet<>();

        Head(InterlockingProject p, String id) {
            p.schema(id).stopLamp().ifPresent(lamp -> levels.put(lamp, 100));
            var signal = p.plan.signals.get(id);
            if (signal != null && signal.configuration() != null)
                for (var col : signal.configuration().columns())
                    for (var lamp : col.lamps()) if (lamp.flashing()) pulse.add(lamp.id());
        }

        void step(
                InterlockingProject p,
                String id,
                Map<String, String> modes,
                int selected,
                long now,
                DesignTrial trial) {
            var live = new LinkedHashSet<String>();
            for (String lamp : p.lamps(id)) {
                var mode = modes.getOrDefault(lamp, "灭");
                int next =
                        feed.step(
                                lamp,
                                now,
                                levels.getOrDefault(lamp, 0),
                                !mode.equals("灭"),
                                pulse.contains(lamp) || mode.equals("闪"),
                                Filaments.Fault.NORMAL);
                levels.put(lamp, next);
                if (feed.feedback(lamp, next)) live.add(lamp);
            }
            boolean flashingYellow = live.stream().anyMatch(lamp -> lamp.startsWith("U")
                    && (pulse.contains(lamp) || "闪".equals(modes.get(lamp))));
            var contacts = p.schema(id).provedAspect(live, flashingYellow, modes);
            contacts.forEach((key, value) -> trial.observe(id, key, Value.of(value)));
            trial.observe(id, "主灯丝断丝", Value.OFF);
            var display = p.departure(id);
            if (display.directions() > 0) {
                RelayField.stepIndicator(levels, display.directions(), selected);
                for (int i = 0; i < RouteIndicator.LENSES; i++) {
                    var level = levels.get(RouteIndicator.lens(i));
                    if (level != null)
                        trial.observe(
                                id, RouteIndicator.feedback(i), Value.of(RelayField.ok(level)));
                }
            }
        }
    }

    void reset() {
        motors.clear();
        heads.clear();
        manual.clear();
        clock = 0;
        begin();
        publishedCommands = Map.of();
        publishedLamps = Map.of();
    }

    void retain(InterlockingProject p) {
        manual.retainAll(p.objects.keySet());
        motors.keySet().retainAll(p.plan.arms.keySet());
        heads.keySet().retainAll(p.plan.signals.keySet());
        begin();
        publishedCommands = Map.of();
        publishedLamps = Map.of();
    }

    void restore(String id) {
        manual.remove(id);
        motors.remove(id);
        heads.remove(id);
    }

    boolean manual(String id) {
        return manual.contains(id);
    }

    void override(String id, boolean enabled) {
        if (enabled) manual.add(id);
        else manual.remove(id);
    }

    void begin() {
        commands.clear();
        lamps.clear();
        selections.clear();
    }

    void points(String id, Node out, Preview result) {
        commands.put(
                id,
                LogicExecution.pointMask(
                        out.sources.size(),
                        i -> result.values().getOrDefault(out.sources.get(i), Value.UNKNOWN),
                        i -> out.sources.get(i) != 0));
    }

    void light(String id, Preview result, int selection) {
        lamps.put(id, result.lampModes());
        if (selection != 0) selections.put(id, selection);
    }

    void advance(InterlockingProject p, DesignTrial trial) {
        clock++;
        var multiple = new HashSet<String>();
        for (var entry : commands.entrySet()) {
            String id = entry.getKey();
            var motor = motors.computeIfAbsent(id, k -> new PointMachine());
            if (manual(id)) continue;
            motor.command(RelayField.command(p, id, entry.getValue()));
            var site = p.plan.sites.get(id);
            var fork = p.plan.measured.get(site);
            if (fork != null && fork.exits().size() > 2) multiple.add(site);
            else motor.tick();
        }
        for (String site : multiple) {
            var fork = p.plan.measured.get(site);
            var group = new PointMachine[fork.exits().size() - 1];
            for (String id : p.plan.drives(site)) {
                var motor = motors.get(id);
                if (motor != null && manual(id)) motor.command(0);
                group[p.plan.machineSlots.get(id)] = motor;
            }
            SwitchGeometry.move(group, fork.normal());
        }
        commands.forEach(
                (id, command) -> {
                    if (manual(id)) return;
                    boolean flip = p.inverted(id);
                    motors.get(id)
                            .feedback(
                                    (pin, v) ->
                                            trial.observe(
                                                    id,
                                                    flip ? RelayField.swap(pin) : pin,
                                                    Value.of(v)));
                });
        lamps.forEach(
                (id, command) -> {
                    if (!manual(id))
                        heads.computeIfAbsent(id, k -> new Head(p, k))
                                .step(p, id, command, selections.getOrDefault(id, 0), clock, trial);
                });
    }

    void publish() {
        publishedCommands =
                commands.isEmpty()
                        ? Map.of()
                        : Collections.unmodifiableMap(new LinkedHashMap<>(commands));
        if (lamps.isEmpty()) {
            publishedLamps = Map.of();
        } else {
            var copy = new LinkedHashMap<String, Map<String, String>>(lamps.size());
            lamps.forEach(
                    (k, v) -> copy.put(k, Collections.unmodifiableMap(new LinkedHashMap<>(v))));
            publishedLamps = Collections.unmodifiableMap(copy);
        }
    }

    record Wait(String device, String text) {}

    Wait waiting(InterlockingProject p, DesignTrial trial) {
        for (var e : publishedCommands.entrySet()) {
            String id = e.getKey();
            int mask = e.getValue();
            if (mask == 0) continue;
            String text = "";
            if ((mask & 3) == 3 || (mask & 12) == 12) text = "指令冲突";
            else if ((mask & 2) != 0 && trial.get(id, "反位表示") != Value.ON) text = "等待反位";
            else if ((mask & 1) != 0 && trial.get(id, "定位表示") != Value.ON) text = "等待定位";
            else if ((mask & 4) != 0 && trial.get(id, "锁闭表示") != Value.ON) text = "等待锁闭";
            else if ((mask & 8) != 0 && trial.get(id, "解锁表示") != Value.ON) text = "等待解锁";
            if (text.isEmpty()) continue;
            String state =
                    trial.get(id, "转换中") == Value.ON
                            ? "转换中"
                            : trial.get(id, "定位表示") == Value.ON
                                    ? "定位"
                                    : trial.get(id, "反位表示") == Value.ON ? "反位" : "无表示";
            return new Wait(
                    id, p.name(id) + " · " + text + " · " + state + (manual(id) ? "（手动）" : ""));
        }
        for (var e : publishedLamps.entrySet()) {
            String id = e.getKey();
            for (var lens : e.getValue().entrySet()) {
                boolean lit = !lens.getValue().equals("灭");
                if (trial.get(id, lens.getKey()) != Value.of(lit))
                    return new Wait(id, p.name(id) + " · 等待灯光反馈" + (manual(id) ? "（手动）" : ""));
            }
        }
        return null;
    }
}
