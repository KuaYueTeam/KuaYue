package cn.kycraft.kuayue.coupling;

import cn.kycraft.kuayue.coupling.conductor.Conductable;
import cn.kycraft.kuayue.coupling.conductor.ConductorType;
import com.simibubi.create.Create;
import com.simibubi.create.content.trains.GlobalRailwayManager;
import net.createmod.catnip.data.Pair;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceLocation;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.Objects;

public class CarriageAdditionalData {

    public int bogeyCount;
    public int blockCount;
    public BlockPos secondBogeyPos;
    public boolean shouldRemap = false;
    public @NotNull Pair<@Nullable Conductable, @Nullable Conductable> conductors;
    public boolean valid = true;

    public static CarriageAdditionalData invalid() {
        CarriageAdditionalData data = new CarriageAdditionalData(0, 0, BlockPos.ZERO);
        data.valid = false;
        return data;
    }

    public CarriageAdditionalData(int blockCount, int bogeyCount, BlockPos secondBogeyPos) {
        this(blockCount, bogeyCount, secondBogeyPos, Pair.of(null, null));
    }

    public CarriageAdditionalData(
            int blockCount,
            int bogeyCount,
            BlockPos secondBogeyPos,
            @NotNull Pair<@Nullable Conductable, @Nullable Conductable> conductors
    ) {
        this.blockCount = blockCount;
        this.bogeyCount = bogeyCount;
        this.secondBogeyPos = secondBogeyPos != null ? secondBogeyPos : BlockPos.ZERO;
        this.conductors = Objects.requireNonNull(conductors, "conductors");
    }

    public CarriageAdditionalData(CompoundTag nbt) {
        this(nbt, Create.RAILWAYS);
    }

    public CarriageAdditionalData(CompoundTag nbt, @Nullable GlobalRailwayManager railway) {
        this.blockCount = nbt.getInt("blockCount");
        this.bogeyCount = nbt.getInt("bogeyCount");
        this.secondBogeyPos = new BlockPos(
                nbt.getInt("secondBogeyPosX"),
                nbt.getInt("secondBogeyPosY"),
                nbt.getInt("secondBogeyPosZ")
        );
        Conductable first = readConductor(nbt, "conductor1", railway);
        Conductable second = readConductor(nbt, "conductor2", railway);
        this.conductors = Pair.of(first, second);
        this.shouldRemap = nbt.getBoolean("shouldRemap");
    }

    private static @Nullable Conductable readConductor(
            CompoundTag parent,
            String key,
            @Nullable GlobalRailwayManager railway
    ) {
        if (!parent.contains(key)) {
            return null;
        }
        CompoundTag conductorTag = parent.getCompound(key);
        ResourceLocation typeId = ResourceLocation.tryParse(conductorTag.getString("type"));
        if (typeId == null) {
            return null;
        }
        ConductorType type = ConductorType.get(typeId);
        return type != null ? type.build(railway, conductorTag) : null;
    }

    public @Nullable Conductable getFirstConductor() {
        return conductors.getFirst();
    }

    public @Nullable Conductable getSecondConductor() {
        return conductors.getSecond();
    }

    public boolean hasFirstConductor() {
        return conductors.getFirst() != null;
    }

    public boolean hasSecondConductor() {
        return conductors.getSecond() != null;
    }

    public void reverse() {
        Conductable first = conductors.getFirst();
        Conductable second = conductors.getSecond();
        if (first != null) {
            first.setLeading(!first.isLeading());
        }
        if (second != null) {
            second.setLeading(!second.isLeading());
        }
        this.conductors = Pair.of(second, first);
    }

    public void write(CompoundTag nbt) {
        nbt.putInt("blockCount", blockCount);
        nbt.putInt("bogeyCount", bogeyCount);
        nbt.putInt("secondBogeyPosX", secondBogeyPos.getX());
        nbt.putInt("secondBogeyPosY", secondBogeyPos.getY());
        nbt.putInt("secondBogeyPosZ", secondBogeyPos.getZ());
        if (conductors.getFirst() != null) {
            CompoundTag conductorTag = new CompoundTag();
            conductorTag.putString("type", conductors.getFirst().type().id().toString());
            conductors.getFirst().write(conductorTag);
            nbt.put("conductor1", conductorTag);
        }
        if (conductors.getSecond() != null) {
            CompoundTag conductorTag = new CompoundTag();
            conductorTag.putString("type", conductors.getSecond().type().id().toString());
            conductors.getSecond().write(conductorTag);
            nbt.put("conductor2", conductorTag);
        }
        nbt.putBoolean("shouldRemap", shouldRemap);
    }
}
