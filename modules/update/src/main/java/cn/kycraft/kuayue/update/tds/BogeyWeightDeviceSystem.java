package cn.kycraft.kuayue.update.tds;

import cn.kycraft.kuayue.KuaYue;
import cn.kycraft.kuayue.update.UpdateManager;
import com.simibubi.create.content.trains.entity.Train;
import cn.kycraft.lattice.create.compat.createconsist.TrainAssemblyChanged;
import cn.kycraft.lattice.create.content.train.device.TrainDeviceManager;
import cn.kycraft.lattice.create.content.train.device.TrainDeviceRegistry;
import cn.kycraft.lattice.create.content.train.device.TrainDeviceSystem;
import cn.kycraft.lattice.create.content.train.device.TrainDeviceSystemType;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.Level;
import org.jetbrains.annotations.Nullable;

import java.util.Collection;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;

/**
 * Train-wide catalogue for sync and old saves. CarriageBogeyWeights counts installed axles.
 * Serves as the KuaYue 2.0 TDS target for KuaYue 1.0's {@code BogeyAdditionalData}.
 */
public class BogeyWeightDeviceSystem extends TrainDeviceSystem {

    public static final ResourceLocation ID =
            ResourceLocation.fromNamespaceAndPath(KuaYue.MODID, "bogey_weight");

    public static final TrainDeviceSystemType<BogeyWeightDeviceSystem> TYPE =
            TrainDeviceSystemType.of(ID, BogeyWeightDeviceSystem::new);

    public static final String TAG_BOGEYS = "Bogeys";
    public static final String TAG_STYLE = "style";
    public static final String TAG_SIZE = "size";
    public static final String TAG_AXLE_COUNT = "axle_count";
    public static final String TAG_MAX_WEIGHT_PER_AXLE = "max_weight_per_axle";

    private static boolean registered = false;

    public record BogeyKey(ResourceLocation styleId, ResourceLocation sizeId) {
        public BogeyKey {
            Objects.requireNonNull(styleId, "styleId");
            Objects.requireNonNull(sizeId, "sizeId");
        }
    }

    public record BogeyWeightEntry(
            ResourceLocation styleId,
            ResourceLocation sizeId,
            int axleCount,
            float maxWeightPerAxle
    ) {
        public BogeyWeightEntry {
            Objects.requireNonNull(styleId, "styleId");
            Objects.requireNonNull(sizeId, "sizeId");
            axleCount = axleCount < 1 ? 2 : axleCount;
            maxWeightPerAxle = maxWeightPerAxle <= 0f ? Float.MAX_VALUE : maxWeightPerAxle;
        }

        public BogeyKey key() {
            return new BogeyKey(styleId, sizeId);
        }

        public float maxWeight() {
            return maxWeightPerAxle * (float) axleCount;
        }

        public CompoundTag toTag() {
            CompoundTag tag = new CompoundTag();
            tag.putString(TAG_STYLE, styleId.toString());
            tag.putString(TAG_SIZE, sizeId.toString());
            tag.putInt(TAG_AXLE_COUNT, axleCount);
            tag.putFloat(TAG_MAX_WEIGHT_PER_AXLE, maxWeightPerAxle);
            return tag;
        }

        public static @Nullable BogeyWeightEntry fromTag(CompoundTag tag) {
            ResourceLocation style = ResourceLocation.tryParse(tag.getString(TAG_STYLE));
            ResourceLocation size = ResourceLocation.tryParse(tag.getString(TAG_SIZE));
            if (style == null || size == null) {
                return null;
            }
            return new BogeyWeightEntry(
                    style,
                    size,
                    tag.getInt(TAG_AXLE_COUNT),
                    tag.getFloat(TAG_MAX_WEIGHT_PER_AXLE)
            );
        }
    }

    private final Map<BogeyKey, BogeyWeightEntry> entries = new LinkedHashMap<>();

    public BogeyWeightDeviceSystem(@Nullable TrainDeviceManager manager) {
        super(manager);
    }

    public static synchronized void register() {
        if (!registered && TrainDeviceRegistry.get(ID) == null) {
            CarriageBogeyWeights.TYPE.register(false);
            TrainDeviceRegistry.register(ID, TYPE, true);
            registered = true;
        }
    }

    public static @Nullable BogeyWeightDeviceSystem get(@Nullable Train train) {
        if (train == null) {
            return null;
        }
        TrainDeviceManager manager = TrainDeviceManager.getManager(train);
        return manager != null ? manager.getSystem(TYPE) : null;
    }

    public static @Nullable BogeyWeightDeviceSystem getOrCreate(@Nullable Train train) {
        if (train == null) {
            return null;
        }
        TrainDeviceManager manager = TrainDeviceManager.getManager(train);
        return manager != null ? manager.getOrCreateSystem(TYPE) : null;
    }

    public Map<BogeyKey, BogeyWeightEntry> getEntries() {
        return Collections.unmodifiableMap(entries);
    }

    public @Nullable BogeyWeightEntry getEntry(ResourceLocation styleId, ResourceLocation sizeId) {
        return entries.get(new BogeyKey(styleId, sizeId));
    }

    public void putEntry(BogeyWeightEntry entry) {
        Objects.requireNonNull(entry, "entry");
        entries.put(entry.key(), entry);
        markSyncDirty();
    }

    public void replaceEntries(Collection<BogeyWeightEntry> newEntries) {
        entries.clear();
        for (BogeyWeightEntry entry : Objects.requireNonNull(newEntries, "newEntries")) {
            entries.put(entry.key(), entry);
        }
        markSyncDirty();
    }

    public float totalMaxWeight() {
        float sum = 0f;
        if (manager != null && manager.getTrain() != null && registered) {
            for (var car : manager.carriages())
                for (var entry : CarriageBogeyWeights.TYPE.get(car).installed())
                    sum += entry.maxWeight();
            return sum;
        }
        for (BogeyWeightEntry entry : entries.values()) {
            sum += entry.maxWeight();
        }
        return sum;
    }

    @Override
    public void initializeServer(Level level) {
        super.initializeServer(level);
        if (manager != null && manager.getTrain() != null && entries.isEmpty()) {
            UpdateManager.getInstance().bindLoadedBogeyDataToTrain(manager.getTrain(), false);
        }
    }

    @Override
    public void onConsistObserved(boolean identitiesReliable, @Nullable TrainAssemblyChanged mapping) {
        super.onConsistObserved(identitiesReliable, mapping);
        if (manager != null && manager.getTrain() != null) {
            UpdateManager.getInstance().bindLoadedBogeyDataToTrain(manager.getTrain(), mapping != null);
        }
    }

    @Override
    protected void writeData(CompoundTag data) {
        writeEntries(data);
    }

    @Override
    protected void readData(CompoundTag data, int version) {
        readEntries(data);
    }

    @Override
    public boolean isSyncEnabled() {
        return true;
    }

    @Override
    public void writeSyncTag(CompoundTag tag) {
        writeEntries(tag);
    }

    @Override
    public void readSyncTag(CompoundTag tag, int version) {
        readEntries(tag);
    }

    public void writeEntries(CompoundTag tag) {
        ListTag list = new ListTag();
        for (BogeyWeightEntry entry : entries.values()) {
            list.add(entry.toTag());
        }
        tag.put(TAG_BOGEYS, list);
    }

    public void readEntries(CompoundTag tag) {
        entries.clear();
        if (!tag.contains(TAG_BOGEYS, Tag.TAG_LIST)) {
            return;
        }
        ListTag list = tag.getList(TAG_BOGEYS, Tag.TAG_COMPOUND);
        for (int i = 0; i < list.size(); i++) {
            BogeyWeightEntry entry = BogeyWeightEntry.fromTag(list.getCompound(i));
            if (entry != null) {
                entries.put(entry.key(), entry);
            }
        }
    }
}
