package cn.kycraft.kuayue.interlocking.signal.axle;

import com.simibubi.create.Create;
import com.simibubi.create.content.trains.graph.DimensionPalette;
import com.simibubi.create.content.trains.signal.SingleBlockEntityEdgePoint;
import cn.kycraft.lattice.create.content.train.device.AxlePassageSensor;
import cn.kycraft.lattice.create.content.train.device.TrainDeviceManager;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;

/** The graph owns the totals even while the wayside block's chunk is unloaded. */
public final class AxleCounter extends SingleBlockEntityEdgePoint implements AxlePassageSensor {
    private long forward;
    private long reverse;

    @Override
    public void onAxlePassage(TrainDeviceManager train, boolean towardsPrimary) {
        // Create already orients the single-BE edge location in the selected track direction.
        if (towardsPrimary) forward++;
        else reverse++;
        Create.RAILWAYS.markTracksDirty();
    }

    public long forward() { return forward; }
    public long reverse() { return reverse; }

    /** Resets both directional counters to zero and marks railway state dirty. */
    public void reset() {
        if (forward == 0 && reverse == 0) return;
        forward = 0;
        reverse = 0;
        if (Create.RAILWAYS != null) Create.RAILWAYS.markTracksDirty();
    }

    @Override
    public void write(CompoundTag tag, HolderLookup.Provider registries, DimensionPalette dimensions) {
        super.write(tag, registries, dimensions);
        tag.putLong("Forward", forward);
        tag.putLong("Reverse", reverse);
    }

    @Override
    public void read(CompoundTag tag, HolderLookup.Provider registries, boolean migration, DimensionPalette dimensions) {
        super.read(tag, registries, migration, dimensions);
        forward = tag.getLong("Forward");
        reverse = tag.getLong("Reverse");
    }
}
