package cn.kycraft.kuayue.coupling;

import cn.kycraft.kuayue.coupling.conductor.Conductable;
import cn.kycraft.kuayue.coupling.conductor.ConductorLocation;
import com.simibubi.create.Create;
import com.simibubi.create.content.trains.GlobalRailwayManager;
import com.simibubi.create.content.trains.entity.Train;
import net.createmod.catnip.data.Pair;
import net.minecraft.nbt.CompoundTag;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;

public class TrainAdditionalData {

    private final UUID train;
    private final List<CarriageAdditionalData> carriages;
    private final Map<ConductorLocation, Conductable> conductorMap;

    public TrainAdditionalData(Train train) {
        this(train.id, new ArrayList<>());
    }

    public TrainAdditionalData(UUID trainId, List<CarriageAdditionalData> carriages) {
        this.train = Objects.requireNonNull(trainId, "trainId");
        this.carriages = new ArrayList<>(Objects.requireNonNull(carriages, "carriages"));
        this.conductorMap = new HashMap<>();
        rebuildConductorMap();
    }

    public TrainAdditionalData(CompoundTag nbt) {
        this(nbt, Create.RAILWAYS);
    }

    public TrainAdditionalData(CompoundTag nbt, @Nullable GlobalRailwayManager railway) {
        this.train = nbt.getUUID("trainId");
        this.carriages = new ArrayList<>();
        this.conductorMap = new HashMap<>();
        read(nbt, railway);
    }

    public UUID getTrain() {
        return train;
    }

    public List<CarriageAdditionalData> getCarriages() {
        return carriages;
    }

    public Map<ConductorLocation, Conductable> getConductorMap() {
        return conductorMap;
    }

    public void rebuildConductorMap() {
        conductorMap.clear();
        for (CarriageAdditionalData data : carriages) {
            if (data.hasFirstConductor()) {
                Conductable first = data.getFirstConductor();
                conductorMap.put(first.getLoc(), first);
            }
            if (data.hasSecondConductor()) {
                Conductable second = data.getSecondConductor();
                conductorMap.put(second.getLoc(), second);
            }
        }
    }

    public @Nullable Conductable getConductorAt(@NotNull ConductorLocation loc) {
        return conductorMap.get(loc);
    }

    public @NotNull Pair<@Nullable Conductable, @Nullable Conductable> getSidedConductors() {
        if (carriages.isEmpty()) {
            return Pair.of(null, null);
        }
        Conductable head = carriages.get(0).getFirstConductor();
        Conductable tail = carriages.get(carriages.size() - 1).getSecondConductor();
        return Pair.of(head, tail);
    }

    public void write(CompoundTag nbt) {
        nbt.putUUID("trainId", train);
        for (int i = 0; i < carriages.size(); i++) {
            CompoundTag tag = new CompoundTag();
            carriages.get(i).write(tag);
            nbt.put("conductor" + i, tag);
        }
    }

    private void read(CompoundTag nbt, @Nullable GlobalRailwayManager railway) {
        int i = 0;
        List<CompoundTag> rawTags = new ArrayList<>();
        while (nbt.contains("conductor" + i)) {
            CompoundTag tag = nbt.getCompound("conductor" + i);
            rawTags.add(tag);
            CarriageAdditionalData data = new CarriageAdditionalData(tag, railway);
            carriages.add(data);
            i++;
        }
        rebuildConductorMap();

        for (int index = 0; index < carriages.size(); index++) {
            CarriageAdditionalData data = carriages.get(index);
            CompoundTag tag = rawTags.get(index);
            if (data.hasFirstConductor() && tag.contains("conductor1")) {
                data.getFirstConductor().read(this, tag.getCompound("conductor1"));
            }
            if (data.hasSecondConductor() && tag.contains("conductor2")) {
                data.getSecondConductor().read(this, tag.getCompound("conductor2"));
            }
        }
    }
}
