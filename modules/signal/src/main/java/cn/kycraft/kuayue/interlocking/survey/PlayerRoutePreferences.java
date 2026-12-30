package cn.kycraft.kuayue.interlocking.survey;

import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.entity.player.Player;

import java.util.UUID;

/** Persistence adapter for each player's last selected track layout and passage. */
final class PlayerRoutePreferences {
    private PlayerRoutePreferences() {}

    static RouteService read(Player player, UUID line) {
        if (line == null) return null;
        var t = player.getPersistentData().getCompound("kuayue:route/" + line);
        return t.isEmpty() || !t.contains("SingleTrack")
                ? null
                : new RouteService(
                        line,
                        t.getBoolean("SingleTrack"),
                        t.getInt("Pass"));
    }

    static void write(Player player, RouteService service) {
        var t = new CompoundTag();
        t.putBoolean("SingleTrack", service.singleTrack());
        t.putInt("Pass", service.pass());
        player.getPersistentData().put("kuayue:route/" + service.line(), t);
    }
}
