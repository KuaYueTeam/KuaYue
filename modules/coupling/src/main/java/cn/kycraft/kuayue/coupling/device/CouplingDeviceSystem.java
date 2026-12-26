package cn.kycraft.kuayue.coupling.device;

import cn.kycraft.kuayue.KuaYue;
import cn.kycraft.kuayue.coupling.CarriageAdditionalData;
import cn.kycraft.kuayue.coupling.attachment.PortInteraction;
import cn.kycraft.kuayue.coupling.attachment.CarriagePorts;
import cn.kycraft.kuayue.coupling.attachment.TrainLine;
import cn.kycraft.kuayue.coupling.conductor.Conductable;
import cn.kycraft.kuayue.coupling.conductor.ConductorLocation;
import com.simibubi.create.Create;
import com.simibubi.create.content.trains.GlobalRailwayManager;
import com.simibubi.create.content.trains.entity.Train;
import cn.kycraft.lattice.create.compat.createconsist.TrainAssemblies;
import cn.kycraft.lattice.create.compat.createconsist.TrainAssemblyChanged;
import cn.kycraft.lattice.create.content.train.device.TrainDeviceManager;
import cn.kycraft.lattice.create.content.train.device.TrainDeviceProvider;
import cn.kycraft.lattice.create.content.train.device.TrainDeviceRegistry;
import cn.kycraft.lattice.create.content.train.device.TrainDeviceSystem;
import cn.kycraft.lattice.create.content.train.device.TrainDeviceSystemType;
import net.createmod.catnip.data.Pair;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceLocation;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * Per-train coupling state managed by Lattice's {@link TrainDeviceSystem} (TDS).
 * Handles NBT persistence and server-to-client synchronization automatically via TDS.
 */
public class CouplingDeviceSystem extends TrainDeviceSystem implements TrainDeviceManager.TrainLines {

    public static final ResourceLocation ID =
            ResourceLocation.fromNamespaceAndPath(KuaYue.MODID, "coupling");

    public static final TrainDeviceSystemType<CouplingDeviceSystem> TYPE =
            TrainDeviceSystemType.of(ID, CouplingDeviceSystem::new);

    private static boolean registered = false;

    private final List<CarriageAdditionalData> carriages = new ArrayList<>();
    private final Map<ConductorLocation, Conductable> conductorMap = new HashMap<>();
    private List<java.util.UUID> indexedCarriageIds = List.of();

    public CouplingDeviceSystem(@Nullable TrainDeviceManager manager) {
        super(manager);
    }

    public static synchronized void register() {
        if (!registered && TrainDeviceRegistry.get(ID) == null) {
            CarriagePorts.TYPE.register(false);
            cn.kycraft.kuayue.coupling.air.CarriageAir.TYPE.register(true);
            TrainDeviceRegistry.register(ID, TYPE, true);
            registered = true;
        }
    }

    public static @Nullable CouplingDeviceSystem get(@Nullable Train train) {
        if (train == null || !(train instanceof TrainDeviceProvider)) {
            return null;
        }
        TrainDeviceManager manager = TrainDeviceManager.getManager(train);
        return manager != null ? manager.getSystem(TYPE) : null;
    }

    public static @Nullable CouplingDeviceSystem getOrCreate(@Nullable Train train) {
        if (train == null || !(train instanceof TrainDeviceProvider)) {
            return null;
        }
        TrainDeviceManager manager = TrainDeviceManager.getManager(train);
        return manager != null ? manager.getOrCreateSystem(TYPE) : null;
    }

    public List<CarriageAdditionalData> getCarriages() {
        return carriages;
    }

    public Map<ConductorLocation, Conductable> getConductorMap() {
        return conductorMap;
    }

    public void replaceCarriages(List<CarriageAdditionalData> newCarriages) {
        carriages.clear();
        carriages.addAll(Objects.requireNonNull(newCarriages, "newCarriages"));
        // Reading the port managers can synchronously notify us of the preceding
        // consist change. These rows already describe the new order.
        indexedCarriageIds =
                manager != null && manager.getTrain() != null
                        ? List.copyOf(TrainAssemblies.carriageIds(manager.getTrain()))
                        : List.of();
        attachPorts(true);
        if (manager != null && manager.getTrain().carriages.size() == carriages.size()) {
            for (int i=0; i<carriages.size(); i++) {
                var ports = carriages.get(i).ports;
                if (ports.all().isEmpty()) continue;
                var car = manager.getTrain().carriages.get(i);
                car.forEachPresentEntity(entity -> ports.all().forEach(fitting -> PortInteraction.update(entity,fitting)));
            }
        }
        rebuildConductorMap();
        markSyncDirty();
    }

    private void attachPorts(boolean fromScan) {
        if (manager == null || manager.getTrain() == null || !registered) return;
        var cars = manager.carriages();
        if (cars.size() != carriages.size()) return;
        for (int i = 0; i < cars.size(); i++) {
            var local = CarriagePorts.TYPE.get(cars.get(i));
            var data = carriages.get(i);
            if (fromScan || !data.ports.all().isEmpty()) local.replaceFrom(data.ports);
            data.ports = local;
        }
    }

    @Override
    public boolean controlConnected(java.util.UUID from, java.util.UUID to) {
        return connected(from, to, TrainLine.CONTROL);
    }

    /** All line types use the same ordered CDSs and the same physical ends. */
    public boolean connected(java.util.UUID from, java.util.UUID to, TrainLine line) {
        return connected(from, line, to, line);
    }

    public boolean connected(java.util.UUID from, TrainLine source, java.util.UUID to, TrainLine destination) {
        if (manager == null) return false;
        var a = manager.findCarriage(from);
        var b = manager.findCarriage(to);
        if (a == null || b == null) return false;
        var cars = manager.carriages();
        if (source.valve() && destination.valve()) {
            var ports = new ArrayList<CarriagePorts>(cars.size());
            for (var car : cars) {
                var local = car.getSystem(CarriagePorts.TYPE);
                ports.add(local == null ? new CarriagePorts() : local);
            }
            return CarriagePorts.reachable(ports, a.index(), source, b.index(), destination);
        }
        if (!source.equals(destination)) return false;
        for (int i = Math.min(a.index(), b.index()); i < Math.max(a.index(), b.index()); ++i) {
            var left = cars.get(i).getSystem(CarriagePorts.TYPE);
            var right = cars.get(i + 1).getSystem(CarriagePorts.TYPE);
            if (left == null || right == null || !left.passesTo(right, source)) return false;
        }
        return true;
    }

    public void portsChanged() { markSyncDirty(); }

    public void markHeightDirty() {
        markSyncDirty();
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

    public boolean isIndexedFor(Train train) {
        if (train == null
                || carriages.size() != train.carriages.size()
                || !carriages.stream().allMatch(c -> c.extremitiesInitialized)
                || (!conductorMap.isEmpty()
                        && !conductorMap.values().stream().allMatch(Conductable::isLocalPosInitialized))) {
            return false;
        }
        return !indexedCarriageIds.isEmpty()
                && indexedCarriageIds.equals(TrainAssemblies.carriageIds(train));
    }

    @Override
    protected void writeData(CompoundTag data) {
        writeCarriages(data);
        // Persistent index rows are derived data. Only the physical carriage owns live ports.
        for (int i = 0; i < carriages.size(); i++) {
            var row = data.getCompound("conductor" + i);
            if (i < indexedCarriageIds.size()) row.putUUID("CarriageId", indexedCarriageIds.get(i));
            else row.putBoolean("Unindexed", true);
        }
        if (manager == null || manager.getTrain() == null) return;
        var cars = manager.carriages();
        if (cars.size() != carriages.size()) return;
        // Save one canonical copy on the carriage. Sync packets still include the port snapshot.
        for (int i = 0; i < cars.size(); ++i)
            if (cars.get(i).getSystem(CarriagePorts.TYPE) == carriages.get(i).ports)
                data.getCompound("conductor" + i).remove("EndPorts");
    }

    @Override
    protected void readData(CompoundTag data, int version) {
        readCarriages(data, Create.RAILWAYS);
        attachPorts(false);
        for (var car : carriages) {
            if (missingHook(car.getFirstConductor(), car.ports, true)
                    || missingHook(car.getSecondConductor(), car.ports, false))
                car.extremitiesInitialized = false; // re-index when its physical body is available
        }
    }

    private static boolean missingHook(Conductable hook, CarriagePorts ports, boolean leading) {
        return hook != null && hook.type().equals(cn.kycraft.kuayue.coupling.conductor.AllConductorTypes.JAN)
                && ports.mechanical(leading) == null;
    }

    @Override
    public boolean isSyncEnabled() {
        return true;
    }

    @Override
    public void writeSyncTag(CompoundTag tag) {
        writeCarriages(tag);
    }

    @Override
    public void readSyncTag(CompoundTag tag, int version) {
        readCarriages(tag, null);
        attachPorts(true);
    }

    @Override
    public void onConsistObserved(boolean identitiesReliable, @Nullable TrainAssemblyChanged mapping) {
        super.onConsistObserved(identitiesReliable, mapping);
        if (!identitiesReliable) {
            indexedCarriageIds = List.of();
            return;
        }
        if (mapping != null && !indexedCarriageIds.equals(mapping.after())) {
            applyConsistMapping(mapping);
            markSyncDirty();
        }
    }

    private void applyConsistMapping(TrainAssemblyChanged mapping) {
        int[] newToOld = mapping.newToOldIndex();
        // Detached tables are supplied with an explicit ordering by the caller. A live train
        // also has physical identities against which that ordering must be verified.
        if (mapping.before().size() == carriages.size()
                && (manager == null || indexedCarriageIds.equals(mapping.before()))
                && mapping.movedIn().isEmpty()) {
            List<CarriageAdditionalData> reordered = new ArrayList<>(newToOld.length);
            for (int newIdx = 0; newIdx < newToOld.length; newIdx++) {
                int oldIdx = newToOld[newIdx];
                if (oldIdx < 0 || oldIdx >= carriages.size()) {
                    indexedCarriageIds = List.of();
                    return;
                }
                CarriageAdditionalData data = carriages.get(oldIdx);
                if (data.hasFirstConductor()) {
                    data.getFirstConductor().setTrain(mapping.trainId());
                    data.getFirstConductor().setCarriage(newIdx);
                }
                if (data.hasSecondConductor()) {
                    data.getSecondConductor().setTrain(mapping.trainId());
                    data.getSecondConductor().setCarriage(newIdx);
                }
                reordered.add(data);
            }
            carriages.clear();
            carriages.addAll(reordered);
            attachPorts(false);
            rebuildConductorMap();
            indexedCarriageIds = List.copyOf(mapping.after());
        } else {
            indexedCarriageIds = List.of();
            for (CarriageAdditionalData data : carriages) {
                data.extremitiesInitialized = false;
            }
        }
    }

    public void writeCarriages(CompoundTag nbt) {
        for (int i = 0; i < carriages.size(); i++) {
            CompoundTag tag = new CompoundTag();
            carriages.get(i).write(tag);
            nbt.put("conductor" + i, tag);
        }
    }

    public void readCarriages(CompoundTag nbt, @Nullable GlobalRailwayManager railway) {
        carriages.clear();
        conductorMap.clear();
        indexedCarriageIds = List.of();
        if (manager != null && manager.getTrain() != null) {
            var ids = TrainAssemblies.carriageIds(manager.getTrain());
            if (ids.stream().noneMatch(Objects::isNull) && new java.util.HashSet<>(ids).size() == ids.size())
                indexedCarriageIds = List.copyOf(ids);
        }

        int maxCarriages = (manager != null && manager.getTrain() != null && manager.getTrain().carriages != null)
                ? manager.getTrain().carriages.size()
                : Integer.MAX_VALUE;

        if (manager != null && manager.getTrain() != null) {
            // A reorder between saving the derived table and the carriage list must never
            // apply another carriage's fittings. Rebuild when the real bodies are present.
            for (int row = 0; row < maxCarriages; row++) {
                var tag = nbt.getCompound("conductor" + row);
                if (tag.getBoolean("Unindexed") || tag.contains("CarriageId")
                        && (!tag.hasUUID("CarriageId") || row >= indexedCarriageIds.size()
                                || !tag.getUUID("CarriageId").equals(indexedCarriageIds.get(row)))) {
                    indexedCarriageIds = List.of();
                    return;
                }
            }
        }
        int i = 0;
        List<CompoundTag> rawTags = new ArrayList<>();
        while (nbt.contains("conductor" + i)) {
            if (i >= maxCarriages) {
                break;
            }
            CompoundTag tag = nbt.getCompound("conductor" + i);
            rawTags.add(tag);
            CarriageAdditionalData carriageData = new CarriageAdditionalData(tag, railway);
            Conductable first = carriageData.getFirstConductor();
            Conductable second = carriageData.getSecondConductor();
            if (first != null && (first.carriage() < 0 || first.carriage() >= maxCarriages)) {
                first = null;
            }
            if (second != null && (second.carriage() < 0 || second.carriage() >= maxCarriages)) {
                second = null;
            }
            carriageData.conductors = Pair.of(first, second);
            carriages.add(carriageData);
            i++;
        }
        rebuildConductorMap();

        for (int index = 0; index < carriages.size(); index++) {
            CarriageAdditionalData data = carriages.get(index);
            CompoundTag tag = rawTags.get(index);
            if (data.hasFirstConductor() && tag.contains("conductor1")) {
                data.getFirstConductor().read(this::getConductorAt, tag.getCompound("conductor1"));
            }
            if (data.hasSecondConductor() && tag.contains("conductor2")) {
                data.getSecondConductor().read(this::getConductorAt, tag.getCompound("conductor2"));
            }
        }
    }
}
