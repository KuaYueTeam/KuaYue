package cn.kycraft.kuayue.interlocking.design;

import static cn.kycraft.kuayue.interlocking.design.LogicGraph.*;

import java.util.*;
import java.util.function.IntFunction;

/** Shared three-valued logic, sampled state transitions and priority selection. */
public final class LogicExecution {
    private LogicExecution() {}

    public static Value evaluate(Op op, int count, IntFunction<Value> input) {
        return switch (op) {
            case TRUE -> Value.ON;
            case FALSE -> Value.OFF;
            case NOT -> count == 0 ? Value.UNKNOWN : input.apply(0).inverse();
            case AND, OR, XOR -> {
                if (count == 0) yield Value.UNKNOWN;
                boolean unknown = false, parity = false;
                Value decisive = null;
                for (int i = 0; i < count; i++) {
                    var value = input.apply(i);
                    if (op == Op.AND && value == Value.OFF || op == Op.OR && value == Value.ON) {
                        decisive = value;
                        break;
                    }
                    unknown |= value == Value.UNKNOWN;
                    if (value == Value.ON) parity = !parity;
                }
                yield decisive != null
                        ? decisive
                        : unknown
                                ? Value.UNKNOWN
                                : op == Op.XOR ? Value.of(parity) : Value.of(op == Op.AND);
            }
            default -> count == 0 ? Value.UNKNOWN : input.apply(0);
        };
    }

    public static int mask(int count, IntFunction<Value> input) {
        int result = 0;
        for (int i = 0; i < count; i++) if (input.apply(i) == Value.ON) result |= 1 << i;
        return result;
    }

    /**
     * Fail-safe point command mask: if the lock wire (index 2) is connected and reads UNKNOWN,
     * enforce route lock (bit 2) and withhold unlock (bit 3).
     */
    public static int pointMask(int count, IntFunction<Value> input, IntFunction<Boolean> wired) {
        int result = 0;
        for (int i = 0; i < count; i++) {
            Value v = input.apply(i);
            if (i == 2 && v == Value.UNKNOWN && wired.apply(i)) return 4;
            if (v == Value.ON) result |= 1 << i;
        }
        // Keep a positive conflict visible in the editor, but never drive a motor on it.
        return (result & 12) == 12 ? 12 : result;
    }

    public record Pending(Value target, int duration, long due) {}

    public record Transition(Value value, Pending pending) {}

    public static Value failSafeTarget(
            Value old, Value set, Value reset, Conflict conflict, RelayKind relayKind) {
        if (relayKind != RelayKind.LATCH_COIL
                && old == Value.ON
                && reset == Value.UNKNOWN
                && !(conflict == Conflict.SET && set == Value.ON)) {
            return Value.OFF;
        }
        return conflict.next(old, set, reset);
    }

    /** The first qualifying sample counts as one tick. Interrupted requests lose elapsed time. */
    public static Transition transition(
            long now,
            Value old,
            Value set,
            Value reset,
            Conflict conflict,
            int setDelay,
            int resetDelay,
            Pending previous) {
        return transition(
                now,
                old,
                set,
                reset,
                conflict,
                RelayKind.NEUTRAL_COIL,
                setDelay,
                resetDelay,
                previous);
    }

    public static Transition transition(
            long now,
            Value old,
            Value set,
            Value reset,
            Conflict conflict,
            RelayKind relayKind,
            int setDelay,
            int resetDelay,
            Pending previous) {
        var target = failSafeTarget(old, set, reset, conflict, relayKind);
        if (target == old) return new Transition(old, null);
        int delay = target == Value.ON ? setDelay : resetDelay;
        if (delay <= 1) return new Transition(target, null);
        var wait = previous;
        if (wait == null || wait.target() != target || wait.duration() != delay)
            wait = new Pending(target, delay, now + delay - 1);
        return now >= wait.due() ? new Transition(target, null) : new Transition(old, wait);
    }

    public static Map<String, String> select(
            List<Rule> rules, IntFunction<Value> input, String fallback) {
        var result = new LinkedHashMap<String, String>();
        var selected = new HashSet<String>();
        for (int i = 0; i < rules.size(); i++) {
            var rule = rules.get(i);
            result.putIfAbsent(rule.band(), fallback);
            if (!selected.contains(rule.band()) && input.apply(i) == Value.ON) {
                result.put(rule.band(), rule.code());
                selected.add(rule.band());
            }
        }
        return Collections.unmodifiableMap(result);
    }
}
