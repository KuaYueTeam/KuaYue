package cn.kycraft.kuayue.content.booking;

import net.minecraft.nbt.CompoundTag;

import java.util.*;

/** The physical computer owns the foreground and its viewers. A menu is only a view of it. */
final class ComputerDesk {
    private final Map<UUID, Integer> viewers = new LinkedHashMap<>();
    private CompoundTag desktop = new CompoundTag();
    private long revision;
    private String foreground = "";

    void enter(UUID player) { viewers.put(player, -1); }
    void leave(UUID player) { viewers.remove(player); }
    boolean watching(UUID player) { return viewers.containsKey(player); }
    Collection<UUID> viewers() { return List.copyOf(viewers.keySet()); }
    int menu(UUID player) { return viewers.getOrDefault(player, -1); }
    void menu(UUID player, int id) { viewers.replace(player, id); }

    String foreground() { return foreground; }
    long revision() { return revision; }
    void foreground(String app) {
        foreground = app;
        revision++;
    }

    void write(CompoundTag tag) {
        tag.putLong("Revision", revision);
        tag.put("Desktop", desktop.copy());
        tag.putString("Foreground", foreground);
    }

    boolean change(UUID player, long expected, CompoundTag value) {
        if (!watching(player) || expected != revision || !foreground.isEmpty()) return false;
        if (value.getString("User").length() > 24 || value.getList("Windows", 10).size() > 128)
            throw new IllegalArgumentException("桌面窗口资料无效");
        if (!desktop.equals(value)) {
            desktop = value.copy();
            revision++;
        }
        return true;
    }
}
