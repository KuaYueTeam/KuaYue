package cn.kycraft.kuayue.overhead_line.pantograph.power;

import cn.kycraft.kuayue.overhead_line.pantograph.entity.PantographIdentity;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.Vec3;
import java.util.Map;
import java.util.WeakHashMap;

/** Server-thread gate between animation completion and the electrical port. */
public final class PantographConnection {
    private static final Map<ServerLevel, Map<PantographIdentity, PantographConnection>> ACTIVE = new WeakHashMap<>();
    private boolean acknowledged;
    private boolean enabled;
    private int contactTicks;
    private Vec3 location;
    private long lastTick;

    public static void onRaiseFinished(Player player, PantographIdentity id) {
        if (!(player.level() instanceof ServerLevel level) || !level.dimension().location().equals(id.dimension())) return;
        var connections = ACTIVE.get(level);
        var gate = connections == null ? null : connections.get(id);
        if (gate != null && level.getGameTime() - gate.lastTick <= 2
                && player.distanceToSqr(gate.location) <= 256 * 256) gate.acknowledge();
    }

    void acknowledge() {
        acknowledged = true;
    }

    public void reset() {
        acknowledged = enabled = false;
        contactTicks = 0;
    }

    public boolean tick(ServerLevel level, PantographIdentity id, Vec3 head, boolean raised, boolean touching) {
        if (!raised) {
            reset();
            return false;
        }
        location = head;
        lastTick = level.getGameTime();
        var map = ACTIVE.computeIfAbsent(level, ignored -> new WeakHashMap<>());
        if (map.get(id) != this) {
            map.remove(id);
            map.put(id, this);
        }
        return allowContact(touching);
    }

    // Unobserved trains and restored saves may never receive a client acknowledgement.
    boolean allowContact(boolean touching) {
        if (!touching) {
            contactTicks = 0;
            return false;
        }
        if (!enabled && (acknowledged || ++contactTicks >= 20)) enabled = true;
        return enabled;
    }
}
