package cn.kycraft.kuayue.interlocking.signal;

import net.minecraft.nbt.CompoundTag;

import java.util.*;

/**
 * Physical lamp failures belong to the installed TEP, never to a particular interlocking drawing.
 */
public final class Filaments {
    public enum Fault {
        NORMAL,
        MAIN,
        SPARE,
        BOTH;

        public boolean available() {
            return this != BOTH;
        }

        public boolean mainBroken() {
            return this == MAIN || this == BOTH;
        }
    }

    private final Map<String, Fault> faults = new HashMap<>();
    private final Map<String, net.minecraft.nbt.Tag> damagedRecords = new HashMap<>();
    private long revision;

    public long revision() {
        return revision;
    }

    public Fault get(String lens) {
        return faults.getOrDefault(lens, Fault.NORMAL);
    }

    public void set(String lens, Fault value) {
        if (damagedRecords.remove(lens) == null && value == get(lens)) return;
        if (value == Fault.NORMAL) faults.remove(lens);
        else faults.put(lens, value);
        revision++;
    }

    void retain(SignalConfiguration layout) {
        Set<String> ids = new HashSet<>();
        for (var col : layout.columns())
            for (var l : col.lamps()) if (l.color() != SignalConfiguration.Color.K) ids.add(l.id());
        int count = layout.indicator();
        for (int i = 0; i < RouteIndicator.LENSES; i++)
            if (count == SignalConfiguration.AUTO
                    || (RouteIndicator.mounted(Math.max(0, count)) & 1 << i) != 0)
                ids.add(RouteIndicator.lens(i));
        damagedRecords.keySet().retainAll(ids);
        if (faults.keySet().retainAll(ids)) revision++;
    }

    CompoundTag save() {
        var tag = new CompoundTag();
        faults.forEach((k, v) -> tag.putString(k, v.name()));
        damagedRecords.forEach((k, v) -> tag.put(k, v.copy()));
        return tag;
    }

    void load(CompoundTag tag) {
        faults.clear();
        damagedRecords.clear();
        for (String lens : tag.getAllKeys()) {
            String raw = tag.getString(lens);
            try {
                set(lens, Fault.valueOf(raw));
            } catch (IllegalArgumentException e) {
                faults.put(lens, Fault.BOTH);
                damagedRecords.put(lens, tag.get(lens).copy());
                com.mojang.logging.LogUtils.getLogger()
                        .warn("Isolating unknown filament fault '{}' for lens '{}'", raw, lens);
            }
        }
        revision++;
    }
}
