package cn.kycraft.kuayue.interlocking.design;

import cn.kycraft.kuayue.interlocking.signal.Filaments;
import cn.kycraft.kuayue.interlocking.signal.SignalFlash;

import java.util.*;

/**
 * Physical brightness and electrical proof differ during a deliberate dark half-period. A flashing
 * command must first obtain real proof and cannot carry it past lamp failure.
 */
final class LampFeed {
    private final Map<String, Long> flashes = new HashMap<>();
    private final Set<String> proved = new HashSet<>();
    long revision = -1;

    int step(
            String id,
            long now,
            int old,
            boolean requested,
            boolean flashing,
            Filaments.Fault fault) {
        boolean available = requested && fault.available();
        boolean on = available;
        if (available && flashing) {
            long start = flashes.computeIfAbsent(id, k -> now);
            on = SignalFlash.lit(now - start);
        } else flashes.remove(id);
        int next = RelayField.level(old, on);
        if (!available || !flashing) proved.remove(id);
        else if (on && RelayField.ok(next)) proved.add(id);
        return next;
    }

    // Empty or partial aspects must never prove a permissive signal. Contacts for the
    // individual lenses remain independent, including the second yellow on its own circuit.
    static boolean matches(Map<String, String> command, Collection<String> live) {
        if (live.isEmpty()) return false;
        int active = 0;
        for (var entry : command.entrySet())
            if (!entry.getValue().equals("灭")) {
                if (!live.contains(entry.getKey())) return false;
                active++;
            }
        return live.size() == active;
    }

    boolean feedback(String id, int level) {
        return RelayField.ok(level) || proved.contains(id);
    }
}
