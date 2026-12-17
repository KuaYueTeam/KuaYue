package cn.kycraft.kuayue.coupling.conductor;

import net.minecraft.nbt.CompoundTag;

import java.util.Objects;
import java.util.UUID;

public final class ConductorLocation {

    private final UUID trainId;
    private final int carriageIndex;
    private final boolean leading;

    public ConductorLocation(UUID trainId, int carriageIndex, boolean leading) {
        this.trainId = Objects.requireNonNull(trainId, "trainId");
        this.carriageIndex = carriageIndex;
        this.leading = leading;
    }

    public ConductorLocation(CompoundTag tag) {
        this(
                tag.getUUID("trainId"),
                tag.getInt("carriageIndex"),
                tag.getBoolean("isLeading")
        );
    }

    public UUID getTrainId() {
        return trainId;
    }

    public int getCarriageIndex() {
        return carriageIndex;
    }

    public boolean isLeading() {
        return leading;
    }

    public void write(CompoundTag nbt) {
        nbt.putUUID("trainId", trainId);
        nbt.putInt("carriageIndex", carriageIndex);
        nbt.putBoolean("isLeading", leading);
    }

    public CompoundTag toTag() {
        CompoundTag tag = new CompoundTag();
        write(tag);
        return tag;
    }

    @Override
    public boolean equals(Object obj) {
        if (this == obj) {
            return true;
        }
        if (!(obj instanceof ConductorLocation other)) {
            return false;
        }
        return carriageIndex == other.carriageIndex
                && leading == other.leading
                && trainId.equals(other.trainId);
    }

    @Override
    public int hashCode() {
        return Objects.hash(trainId, carriageIndex, leading);
    }

    @Override
    public String toString() {
        return "ConductorLocation{trainId=" + trainId
                + ", carriageIndex=" + carriageIndex
                + ", leading=" + leading + '}';
    }
}
