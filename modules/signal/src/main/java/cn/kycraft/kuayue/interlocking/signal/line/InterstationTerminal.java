package cn.kycraft.kuayue.interlocking.signal.line;

import cn.kycraft.kuayue.interlocking.signal.SignalModule;
import cn.kycraft.kuayue.interlocking.signal.entry.StationEntry;
import cn.kycraft.kuayue.interlocking.survey.*;

import com.simibubi.create.content.trains.graph.*;
import com.simibubi.create.content.trains.signal.TrackEdgePoint;

import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.level.LevelAccessor;
import net.minecraft.world.level.block.entity.BlockEntity;

/** Passive attachment. Does not cut a survey, track circuit or signal group. */
public final class InterstationTerminal extends TrackEdgePoint {
    SurveyRails.Terminal wiring;

    public static SurveyRails.Terminal measured(TrackEdge edge, StationEntry entry) {
        SurveyRails.Terminal result = null;
        for (var point : edge.getEdgeData().getPoints()) {
            if (!(point instanceof InterstationTerminal t)
                    || t.wiring == null
                    || !t.wiring.gate().equals(entry.id)) continue;
            if (result != null
                    || !t.id.equals(t.wiring.id())
                    || t.isPrimary(edge.node2) != entry.isPrimary(edge.node2)
                    || Math.abs(t.getLocationOn(edge) - entry.getLocationOn(edge))
                            > SurveyRails.EPS)
                throw new IllegalArgumentException("站口端子失效或重复，请复查端子箱");
            result = t.wiring;
        }
        return result;
    }

    @Override
    public boolean canMerge() {
        return false;
    }

    @Override
    public boolean canCoexistWith(EdgePointType<?> type, boolean front) {
        return type == SignalModule.STATION_ENTRY.getEdgePoint().getEntry()
                || type == SignalModule.INSULATOR.getEdgePoint().getEntry();
    }

    @Override
    public void invalidate(LevelAccessor level) {}

    @Override
    public void blockEntityAdded(BlockEntity be, boolean front) {}

    @Override
    public void blockEntityRemoved(BlockPos pos, boolean front) {}

    @Override
    public void write(CompoundTag tag, HolderLookup.Provider p, DimensionPalette dimensions) {
        super.write(tag, p, dimensions);
        if (wiring != null) tag.put("Wiring", SurveyDocumentCodec.terminal(wiring));
    }

    @Override
    public void read(
            CompoundTag tag,
            HolderLookup.Provider p,
            boolean migrating,
            DimensionPalette dimensions) {
        super.read(tag, p, migrating, dimensions);
        wiring = SurveyDocumentCodec.terminal(tag.getCompound("Wiring"));
    }
}
