package cn.kycraft.kuayue.driving;

import net.minecraft.network.FriendlyByteBuf;

import java.util.HashMap;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * Volatile presentation of one physical cab. Coordinates are fractions of the available
 * travel for each window, so differently sized displays can reach both edges.
 */
public record CabPresentation(Map<UUID,Integer> windows, UUID front, int switches, boolean expanded, int page) {
    static final CabPresentation EMPTY = new CabPresentation(Map.of(), null, -1, false, 0);
    /** Capture immutable coordinates for a single broadcast. */
    public CabPresentation { windows = Map.copyOf(windows); }

    /** Encode a pair of normalized coordinates. Negative values are reserved for automatic placement. */
    public static int pack(float x, float y) {
        return Math.round(Math.clamp(x,0f,1f)*32767) << 15 | Math.round(Math.clamp(y,0f,1f)*32767);
    }

    /** Horizontal fraction of the window's travel. */
    public static float x(int pair) { return (pair >>> 15) / 32767f; }
    /** Vertical fraction of the window's travel. */
    public static float y(int pair) { return (pair & 32767) / 32767f; }

    void write(FriendlyByteBuf b) {
        b.writeVarInt(windows.size());
        windows.forEach((id, pair) -> { b.writeUUID(id); b.writeVarInt(pair); });
        b.writeBoolean(front != null);
        if (front != null) b.writeUUID(front);
        b.writeVarInt(switches);
        b.writeBoolean(expanded);
        b.writeVarInt(page);
    }

    static CabPresentation read(FriendlyByteBuf b) {
        int count = b.readVarInt();
        if (count < 0 || count > 64) throw new IllegalArgumentException("Invalid cab window count");
        var windows = new HashMap<UUID,Integer>();
        for (int i = 0; i < count; i++) windows.put(b.readUUID(), b.readVarInt());
        return new CabPresentation(windows, b.readBoolean() ? b.readUUID() : null,
                b.readVarInt(), b.readBoolean(), b.readVarInt());
    }

    static final class Desk {
        private final Map<UUID,Integer> positions = new HashMap<>();
        private UUID front;
        private int switches = -1, page;
        private boolean expanded;
        UUID bandHost;

        void apply(UUID device, String key, int value) {
            if (device != null) {
                if (key.equals("window_front")) front = device;
                if (key.equals("window_move") && value >>> 30 == 0) {
                    positions.put(device, value);
                    front = device;
                }
            } else switch (key) {
                case "window_switches" -> { if (value >>> 30 == 0) switches = value; }
                case "window_toggle" -> expanded = !expanded;
                case "window_page" -> page = Math.max(0, page + Integer.signum(value));
            }
        }

        CabPresentation view(Set<UUID> present, int devices) {
            positions.keySet().retainAll(present);
            if (front != null && !present.contains(front)) front = null;
            page = Math.min(page, Math.max(0,(devices - 1) / 5));
            return new CabPresentation(positions, front, switches, expanded, page);
        }
    }
}
