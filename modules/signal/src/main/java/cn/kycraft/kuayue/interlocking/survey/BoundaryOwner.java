package cn.kycraft.kuayue.interlocking.survey;

import com.simibubi.create.Create;
import com.simibubi.create.content.trains.graph.TrackGraph;
import com.simibubi.create.content.trains.signal.TrackEdgePoint;
import net.minecraft.core.BlockPos;
import net.neoforged.neoforge.server.ServerLifecycleHooks;

import java.util.UUID;

/** The sign in the point's dimension and the particular attachment made by the player. */
public record BoundaryOwner(BlockPos sign, UUID binding) {
    /** Schedule server-side cleanup after removal, graph migration or restoration from disk. */
    public static void changed(TrackGraph graph, TrackEdgePoint point) {
        var server = ServerLifecycleHooks.getCurrentServer();
        if (server == null || !server.isSameThread() || point.edgeLocation == null
                || Create.RAILWAYS.trackNetworks.get(graph.id) != graph) return;
        var level = server.getLevel(point.edgeLocation.getFirst().dimension);
        if (level != null) BoundaryLinks.get(level).pending = true;
    }
}
