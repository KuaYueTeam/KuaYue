package cn.kycraft.kuayue.interlocking.survey;

import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.entity.player.Player;

import java.util.UUID;

/** Persistence adapter for each player's last selected direction and passage. */
final class PlayerRoutePreferences {
    private PlayerRoutePreferences() {}

    static RouteService read(Player player, UUID line) {
        if (line == null) return null;
        var t = player.getPersistentData().getCompound("kuayue:route/" + line);
        return t.isEmpty() || !t.contains("Direction")
                ? null
                : new RouteService(
                        line,
                        RouteService.Direction.valueOf(t.getString("Direction")),
                        t.getInt("Pass"));
    }

    static void write(Player player, RouteService service) {
        var t = new CompoundTag();
        t.putString("Direction", service.direction().name());
        t.putInt("Pass", service.pass());
        player.getPersistentData().put("kuayue:route/" + service.line(), t);
    }
}
