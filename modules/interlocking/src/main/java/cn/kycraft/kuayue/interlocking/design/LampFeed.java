package cn.kycraft.kuayue.interlocking.design;

import cn.kycraft.kuayue.interlocking.signal.Filaments;
import cn.kycraft.kuayue.interlocking.signal.SignalFlash;

import java.util.*;

/**
 * Physical brightness and electrical proof differ during a deliberate dark half-period. A flashing
 * command must first obtain real proof and cannot carry it past lamp failure.
 */
public final class LampFeed {
    // Simulation ticks, independent of renderer brightness. A picked steady contact bridges a
    // short lamp change. A commanded flash retains proof only across its scheduled dark half.
    private static final int PICKUP = 2, RELEASE = 4;
    private static final class Contact {
        int powered, off;
        boolean proved, pulsing;
        long start;
    }
    private final Map<String, Contact> contacts = new HashMap<>();
    long revision = -1;
    private final Set<String> requestedLamps = new LinkedHashSet<>();

    /** Never interpret a partially lit multi-lamp command as a less restrictive single aspect. */
    public boolean complete(Set<String> proved) {
        return !proved.isEmpty() && requestedLamps.equals(proved);
    }

    Map<String, String> requestedAspect() {
        var command = new LinkedHashMap<String, String>();
        for (String id : requestedLamps) command.put(id, "亮");
        return command;
    }

    /** Advance the filament, its supervision contact, and the independent visual fade once. */
    public int step(
            String id,
            long now,
            int old,
            boolean requested,
            boolean flashing,
            Filaments.Fault fault) {
        if (!id.startsWith("@")) {
            if (requested) requestedLamps.add(id);
            else requestedLamps.remove(id);
        }
        var c = contacts.computeIfAbsent(id, k -> new Contact());
        boolean available = requested && fault.available();
        boolean pulse = available && flashing;
        if (pulse && !c.pulsing) c.start = now;
        boolean on = available && (!pulse || SignalFlash.lit(now - c.start));
        if (on) {
            c.off = 0;
            if (++c.powered >= PICKUP) {
                c.powered = PICKUP;
                c.proved = true;
            }
        } else if (!pulse) {
            c.powered = 0;
            if (c.pulsing || c.proved && ++c.off > RELEASE) c.proved = false;
        }
        c.pulsing = pulse;
        return InterlockingField.level(old, on);
    }

    /** Only picked contacts, never restored brightness or unpowered lenses. */
    public Set<String> provedLamps() {
        var live = new LinkedHashSet<String>();
        contacts.forEach((k, c) -> { if (c.proved) live.add(k); });
        return live;
    }

    void remove(String id) {
        contacts.remove(id);
    }

    public boolean flashingYellow() {
        for (var e : contacts.entrySet())
            if (e.getKey().startsWith("U") && e.getValue().proved && e.getValue().pulsing) return true;
        return false;
    }

    boolean settling() {
        return contacts.values().stream().anyMatch(c -> c.powered == 1 || c.proved && c.off > 0);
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

    boolean feedback(String id) {
        var c = contacts.get(id);
        return c != null && c.proved;
    }
}
