package cn.kycraft.kuayue.interlocking.signal.turnout;

import com.simibubi.create.content.trains.track.TrackBlockEntity;

import net.minecraft.core.BlockPos;
import net.neoforged.bus.api.Event;
import net.neoforged.neoforge.common.NeoForge;

/** Client request for the track host at the toe. No block-state or graph mutation. */
public final class TurnoutTrackEvent extends Event {
    public final LogicalTurnoutBlockEntity machine;
    public final TrackBlockEntity track;
    public final boolean hide;

    private TurnoutTrackEvent(
            LogicalTurnoutBlockEntity machine, TrackBlockEntity track, boolean hide) {
        this.machine = machine;
        this.track = track;
        this.hide = hide;
    }

    static void send(LogicalTurnoutBlockEntity machine, boolean hide) {
        var level = machine.getLevel();
        var selection = machine.selection;
        if (level == null || !level.isClientSide || selection == null || machine.follower) return;
        var pos =
                BlockPos.containing(
                        selection.site().getLocation().subtract(selection.axis().scale(.4)));
        var target =
                hide
                                && level.hasChunkAt(pos)
                                && level.getBlockEntity(pos) instanceof TrackBlockEntity be
                        ? be
                        : null;
        NeoForge.EVENT_BUS.post(new TurnoutTrackEvent(machine, target, hide && target != null));
    }
}
