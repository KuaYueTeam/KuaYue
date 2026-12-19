package cn.kycraft.kuayue.content.scheduling.transportancy;

import cn.kycraft.kuayue.interlocking.dispatch.InterlockingDispatch.Station;

import net.minecraft.server.level.ServerLevel;

import java.util.List;

/** Read-only view of installed stations in one dimension, taken on the server thread. */
@FunctionalInterface
public interface StationDispatcher {
    List<Station> stations(ServerLevel level);
}
