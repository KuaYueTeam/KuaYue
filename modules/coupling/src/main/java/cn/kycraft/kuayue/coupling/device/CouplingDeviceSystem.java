package cn.kycraft.kuayue.coupling.device;

import cn.kycraft.kuayue.KuaYue;
import cn.kycraft.kuayue.coupling.CarriageAdditionalData;
import cn.kycraft.kuayue.coupling.TrainExtensionSystem;
import cn.kycraft.kuayue.coupling.attachment.CarriagePorts;
import cn.kycraft.kuayue.coupling.attachment.EndFittingBlock;
import cn.kycraft.kuayue.coupling.attachment.PortInteraction;
import cn.kycraft.kuayue.coupling.attachment.TrainLine;
import cn.kycraft.kuayue.coupling.conductor.AllConductorTypes;
import cn.kycraft.kuayue.coupling.conductor.Conductable;
import cn.kycraft.kuayue.coupling.conductor.ConductorLocation;
import cn.kycraft.kuayue.coupling.conductor.ConductorType;
import com.simibubi.create.Create;
import com.simibubi.create.content.trains.GlobalRailwayManager;
import com.simibubi.create.content.trains.entity.Carriage;
import com.simibubi.create.content.trains.entity.CarriageContraption;
import com.simibubi.create.content.trains.entity.CarriageContraptionEntity;
import com.simibubi.create.content.trains.entity.Train;
import cn.kycraft.lattice.create.compat.createconsist.TrainAssemblies;
import cn.kycraft.lattice.create.compat.createconsist.TrainAssemblyChanged;
import cn.kycraft.lattice.create.content.train.device.TrainDeviceManager;
import cn.kycraft.lattice.create.content.train.device.TrainDeviceProvider;
import cn.kycraft.lattice.create.content.train.device.TrainDeviceRegistry;
import cn.kycraft.lattice.create.content.train.device.TrainDeviceSystem;
import cn.kycraft.lattice.create.content.train.device.TrainDeviceSystemType;
import net.createmod.catnip.data.Pair;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.resources.ResourceLocation;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;

/**
 * Per-train coupling state managed by Lattice's {@link TrainDeviceSystem} (TDS).
 * Handles NBT persistence and server-to-client synchronization automatically via TDS.
 */
public class CouplingDeviceSystem extends TrainDeviceSystem implements TrainDeviceManager.TrainLines {

    public static final ResourceLocation ID =
            ResourceLocation.fromNamespaceAndPath(KuaYue.MODID, "coupling");

    public static final TrainDeviceSystemType<CouplingDeviceSystem> TYPE =
            TrainDeviceSystemType.of(ID, CouplingDeviceSystem::new);

    /**
     * Tracks the reliability of the carriage UUID snapshot bound to {@link #carriages}.
     */
    public enum IdentityState {
        /** Not yet bound to a reliable carriage UUID sequence (detached or invalidated). */
        UNBOUND,
        /** Bound to a complete, duplicate-free carriage UUID sequence in {@link #indexedCarriageIds}. */
        INDEXED,
        /** Carriage identities were observed missing or duplicated; raw state is preserved, index is not consumed. */
        UNRELIABLE
    }

    private record AdjacentEdge(UUID left, UUID right) {}

    private static boolean registered = false;

    private final List<CarriageAdditionalData> carriages = new ArrayList<>();
    private final List<CarriageAdditionalData> unmodifiableCarriages = Collections.unmodifiableList(carriages);
    private final Map<ConductorLocation, Conductable> conductorMap = new HashMap<>();
    private final Map<ConductorLocation, Conductable> unmodifiableConductorMap = Collections.unmodifiableMap(conductorMap);
    private List<UUID> indexedCarriageIds = List.of();
    private IdentityState identityState = IdentityState.UNBOUND;
    private boolean replacingCarriages = false;
    private boolean hasPendingCableRefunds = false;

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

    /**
     * Returns an immutable copy of {@code train}'s carriage UUIDs only when every carriage has a
     * non-null, unique identity; otherwise returns {@code null} without throwing.
     */
    public static @Nullable List<UUID> reliableCarriageIds(@Nullable Train train) {
        if (train == null || train.carriages == null) {
            return null;
        }
        List<UUID> raw = TrainAssemblies.carriageIds(train);
        if (raw == null || raw.size() != train.carriages.size()) {
            return null;
        }
        Set<UUID> seen = new HashSet<>(raw.size());
        List<UUID> copy = new ArrayList<>(raw.size());
        for (UUID id : raw) {
            if (id == null || !seen.add(id)) {
                return null;
            }
            copy.add(id);
        }
        return List.copyOf(copy);
    }

    /**
     * Returns an unmodifiable view of this train's per-carriage coupling data.
     * Structural mutations must go through {@link #replaceCarriages(List)} so ports,
     * conductor maps, identity snapshots, and TDS sync state stay consistent.
     */
    public List<CarriageAdditionalData> getCarriages() {
        return unmodifiableCarriages;
    }

    /**
     * Returns an unmodifiable view of the indexed conductor lookup map.
     */
    public Map<ConductorLocation, Conductable> getConductorMap() {
        return unmodifiableConductorMap;
    }

    /**
     * Returns the owning {@link Train} when attached to a live {@link TrainDeviceManager},
     * or {@code null} for detached instances.
     */
    public @Nullable Train getTrain() {
        return manager != null ? manager.getTrain() : null;
    }

    /**
     * Updates the vertical height offset for carriage {@code index}.
     *
     * @return {@code true} if the offset actually changed and sync was marked dirty;
     *         {@code false} if out of range, non-finite, or unchanged within {@code 1e-6f}.
     */
    public boolean setCarriageHeightOffset(int index, float heightOffset) {
        if (!Float.isFinite(heightOffset) || index < 0 || index >= carriages.size()) {
            return false;
        }
        CarriageAdditionalData data = carriages.get(index);
        if (Math.abs(data.heightOffset - heightOffset) < 1e-6f) {
            return false;
        }
        data.heightOffset = heightOffset;
        markHeightDirty();
        return true;
    }

    /**
     * Returns whether any carriage port currently holds an unsettled pending cable refund.
     */
    public boolean hasPendingCableRefunds() {
        return hasPendingCableRefunds;
    }

    /**
     * Settles any pending cable refunds on currently loaded server-side carriage entities.
     */
    public void settleLoadedPendingCables() {
        if (!hasPendingCableRefunds || manager == null || manager.getTrain() == null) {
            return;
        }
        Train train = manager.getTrain();
        if (train.carriages == null || train.carriages.size() != carriages.size()) {
            return;
        }
        boolean settledAny = false;
        for (int i = 0; i < carriages.size(); i++) {
            CarriagePorts ports = carriages.get(i).ports;
            if (ports.all().isEmpty()) {
                continue;
            }
            boolean carHasPending = false;
            for (var mount : ports.all()) {
                if (mount.port().pendingRefundCables() > 0) {
                    carHasPending = true;
                    break;
                }
            }
            if (!carHasPending) {
                continue;
            }
            Carriage car = train.carriages.get(i);
            CarriageContraptionEntity entity = car.anyAvailableEntity();
            if (entity == null || entity.level().isClientSide) {
                continue;
            }
            for (var mount : ports.all()) {
                if (mount.port().pendingRefundCables() > 0) {
                    PortInteraction.update(entity, mount);
                    if (mount.port().pendingRefundCables() == 0) {
                        settledAny = true;
                    }
                }
            }
        }
        refreshPendingCableRefundsFlag();
        if (settledAny) {
            markSyncDirty();
        }
    }

    private void refreshPendingCableRefundsFlag() {
        for (CarriageAdditionalData data : carriages) {
            for (var mount : data.ports.all()) {
                if (mount.port().pendingRefundCables() > 0) {
                    hasPendingCableRefunds = true;
                    return;
                }
            }
        }
        hasPendingCableRefunds = false;
    }

    public IdentityState getIdentityState() {
        return identityState;
    }

    public boolean areIdentitiesReliable() {
        return identityState != IdentityState.UNRELIABLE;
    }

    public List<UUID> getIndexedCarriageIds() {
        return indexedCarriageIds;
    }

    /**
     * Marks carriage identities unreliable without discarding raw carriage data.
     */
    public void markIdentitiesUnreliable() {
        this.identityState = IdentityState.UNRELIABLE;
    }

    /**
     * Replaces the carriage list after reconciling TDS first so a dirty consist remap cannot
     * re-entrantly invalidate the freshly installed data.
     */
    public void replaceCarriages(List<CarriageAdditionalData> newCarriages) {
        Objects.requireNonNull(newCarriages, "newCarriages");
        boolean previousReplacing = replacingCarriages;
        replacingCarriages = true;
        try {
            if (manager != null && manager.getTrain() != null) {
                manager.remapConsistIfNeeded();
            }
            carriages.clear();
            carriages.addAll(newCarriages);
            attachPorts(true);
            if (manager != null && manager.getTrain() != null
                    && manager.getTrain().carriages.size() == carriages.size()) {
                for (int i = 0; i < carriages.size(); i++) {
                    var ports = carriages.get(i).ports;
                    if (ports.all().isEmpty()) continue;
                    var car = manager.getTrain().carriages.get(i);
                    car.forEachPresentEntity(
                            entity -> ports.all().forEach(fitting -> PortInteraction.update(entity, fitting)));
                }
            }
            rebuildConductorMap();
            updateIdentitySnapshotFromTrain();
            refreshPendingCableRefundsFlag();
            markSyncDirty();
        } finally {
            replacingCarriages = previousReplacing;
        }
    }

    private void updateIdentitySnapshotFromTrain() {
        if (manager == null || manager.getTrain() == null) {
            indexedCarriageIds = List.of();
            identityState = IdentityState.UNBOUND;
            return;
        }
        List<UUID> ids = reliableCarriageIds(manager.getTrain());
        if (ids == null) {
            indexedCarriageIds = List.of();
            identityState = IdentityState.UNRELIABLE;
            return;
        }
        if (ids.size() == carriages.size()) {
            indexedCarriageIds = ids;
            identityState = IdentityState.INDEXED;
        } else {
            indexedCarriageIds = List.of();
            identityState = IdentityState.UNBOUND;
        }
    }

    private void invalidateIndex() {
        indexedCarriageIds = List.of();
        identityState = IdentityState.UNBOUND;
        for (CarriageAdditionalData data : carriages) {
            data.extremitiesInitialized = false;
        }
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
    public boolean controlConnected(UUID from, UUID to) {
        return connected(from, to, TrainLine.CONTROL);
    }

    /**
     * Checks whether carriage {@code carriageId} physically has at least one mounted fitting for
     * {@code line}. Unlike {@link #connected(UUID, UUID, TrainLine)}, this never succeeds reflexively
     * when no external fitting is installed.
     */
    public boolean hasLine(UUID carriageId, TrainLine line) {
        if (manager == null || carriageId == null || line == null) {
            return false;
        }
        var car = manager.findCarriage(carriageId);
        if (car == null) {
            return false;
        }
        var local = car.getSystem(CarriagePorts.TYPE);
        return local != null && local.hasLine(line);
    }

    /**
     * Checks reachability along {@code line} between carriages {@code from} and {@code to}.
     *
     * <p>All line types use the same ordered CDSs and the same physical ends. When
     * {@code from.equals(to)}, same-line queries return {@code true} reflexively (zero hops) as long
     * as the carriage belongs to this train, regardless of whether external end fittings are mounted.
     * Call {@link #hasLine(UUID, TrainLine)} to check physical port installation.
     */
    public boolean connected(UUID from, UUID to, TrainLine line) {
        return connected(from, line, to, line);
    }

    /**
     * Checks reachability from {@code (from, source)} to {@code (to, destination)}.
     *
     * <p><b>Same-carriage semantics:</b>
     * <ul>
     *   <li>If {@code from.equals(to)} and {@code source.equals(destination)}, returns {@code true}
     *       reflexively whenever the carriage exists in this train (zero hops). Use
     *       {@link #hasLine(UUID, TrainLine)} to test physical fitting presence.</li>
     *   <li>If {@code from.equals(to)} and {@code !source.equals(destination)}, returns {@code true}
     *       only if both lines are valve lines linked via an actual cross-connected hose loop through
     *       adjacent carriages.</li>
     * </ul>
     */
    public boolean connected(UUID from, TrainLine source, UUID to, TrainLine destination) {
        if (manager == null || from == null || to == null || source == null || destination == null) return false;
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

    /**
     * Connects the mechanical joint between two adjacent carriages using a single shared rule for
     * initial assembly, merging, and consist remapping. Both {@link Conductable} compatibility and
     * {@link CarriagePorts} mechanical port adjacency are updated together.
     */
    public static boolean connectMechanicalJoint(
            @Nullable CarriageAdditionalData left,
            @Nullable CarriageAdditionalData right
    ) {
        if (left == null || right == null) {
            return false;
        }
        Conductable leftTail = left.getSecondConductor();
        Conductable rightHead = right.getFirstConductor();
        if (leftTail != null && rightHead != null && !areMechanicalTypesCompatible(leftTail, rightHead)) {
            return false;
        }
        left.ports.joinMechanical(right.ports);
        var leftMech = left.ports.mechanical(false);
        var rightMech = right.ports.mechanical(true);
        boolean hasMechanicalPorts = leftMech != null || rightMech != null;
        boolean portsJoined = leftMech != null
                && rightMech != null
                && leftMech.port().line().equals(rightMech.port().line())
                && left.ports.passesTo(right.ports, leftMech.port().line());
        if (leftTail != null && rightHead != null && (!hasMechanicalPorts || portsJoined)) {
            leftTail.setConnected(rightHead);
            rightHead.setConnected(leftTail);
            return true;
        }
        return portsJoined;
    }

    private static boolean areMechanicalTypesCompatible(Conductable leftTail, Conductable rightHead) {
        ConductorType a = leftTail.type();
        ConductorType b = rightHead.type();
        return a.equals(b) || a.equals(AllConductorTypes.DUMMY) || b.equals(AllConductorTypes.DUMMY);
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
                || identityState == IdentityState.UNRELIABLE
                || carriages.size() != train.carriages.size()
                || !carriages.stream().allMatch(c -> c.extremitiesInitialized)
                || (!conductorMap.isEmpty()
                        && !conductorMap.values().stream().allMatch(Conductable::isLocalPosInitialized))) {
            return false;
        }
        List<UUID> currentIds = reliableCarriageIds(train);
        if (currentIds == null) {
            return false;
        }
        if (identityState == IdentityState.INDEXED) {
            return indexedCarriageIds.equals(currentIds);
        }
        if (manager != null) {
            return false;
        }
        return indexedCarriageIds.isEmpty() || indexedCarriageIds.equals(currentIds);
    }

    @Override
    protected void writeData(CompoundTag data) {
        // Resolving the physical cars can remap this table. Finish that before writing any rows.
        var cars = manager != null && manager.getTrain() != null ? manager.carriages() : null;
        writeCarriages(data);
        if (cars == null) return;
        TrainExtensionSystem ext = TrainExtensionSystem.getInstance();
        for (int i = 0; i < carriages.size(); ++i) {
            var row = data.getCompound("conductor" + i);
            if (i < indexedCarriageIds.size()) {
                UUID cid = indexedCarriageIds.get(i);
                row.putUUID("CarriageId", cid);
                List<Pair<Boolean, TrainExtensionSystem.CarriageEndId>> peers = ext.cooldownPeersFor(cid);
                if (!peers.isEmpty()) {
                    ListTag peerList = new ListTag();
                    for (var peer : peers) {
                        CompoundTag entry = new CompoundTag();
                        entry.putBoolean("SelfLeading", peer.getFirst());
                        entry.putUUID("PeerCarriageId", peer.getSecond().carriageId());
                        entry.putBoolean("PeerLeading", peer.getSecond().leading());
                        peerList.add(entry);
                    }
                    row.put("CooldownPeers", peerList);
                }
            } else {
                row.putBoolean("Unindexed", true);
            }
            // The physical carriage owns live ports. Sync packets still include the snapshot.
            if (cars.size() == carriages.size() && cars.get(i).getSystem(CarriagePorts.TYPE) == carriages.get(i).ports)
                row.remove("EndPorts");
        }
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
        updateIdentitySnapshotFromTrain();
        restoreCooldownPeers(data);
        refreshPendingCableRefundsFlag();
    }

    private void restoreCooldownPeers(CompoundTag data) {
        if (identityState != IdentityState.INDEXED || indexedCarriageIds.size() != carriages.size()) {
            return;
        }
        TrainExtensionSystem ext = TrainExtensionSystem.getInstance();
        for (int i = 0; i < carriages.size(); i++) {
            CompoundTag row = data.getCompound("conductor" + i);
            if (!row.contains("CooldownPeers", Tag.TAG_LIST)) {
                continue;
            }
            UUID selfId = indexedCarriageIds.get(i);
            ListTag peers = row.getList("CooldownPeers", Tag.TAG_COMPOUND);
            for (int j = 0; j < peers.size(); j++) {
                CompoundTag entry = peers.getCompound(j);
                if (!entry.hasUUID("PeerCarriageId")) {
                    continue;
                }
                ext.registerCooldown(
                        new TrainExtensionSystem.CarriageEndId(selfId, entry.getBoolean("SelfLeading")),
                        new TrainExtensionSystem.CarriageEndId(
                                entry.getUUID("PeerCarriageId"),
                                entry.getBoolean("PeerLeading")
                        )
                );
            }
        }
    }

    private static boolean missingHook(Conductable hook, CarriagePorts ports, boolean leading) {
        return hook != null
                && !hook.type().equals(AllConductorTypes.DUMMY)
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
        updateIdentitySnapshotFromTrain();
    }

    @Override
    public void onConsistObserved(boolean identitiesReliable, @Nullable TrainAssemblyChanged mapping) {
        super.onConsistObserved(identitiesReliable, mapping);
        if (replacingCarriages) {
            return;
        }
        if (!identitiesReliable) {
            identityState = IdentityState.UNRELIABLE;
            return;
        }
        if (mapping != null && !indexedCarriageIds.equals(mapping.after())) {
            applyConsistMapping(mapping);
            markSyncDirty();
            return;
        }
        if (manager != null && manager.getTrain() != null) {
            List<UUID> currentIds = reliableCarriageIds(manager.getTrain());
            if (currentIds == null) {
                identityState = IdentityState.UNRELIABLE;
                return;
            }
            if (identityState == IdentityState.UNRELIABLE) {
                if (!indexedCarriageIds.isEmpty() && indexedCarriageIds.equals(currentIds)) {
                    identityState = IdentityState.INDEXED;
                } else {
                    invalidateIndex();
                }
            } else if (identityState == IdentityState.UNBOUND
                    && !carriages.isEmpty()
                    && currentIds.size() == carriages.size()) {
                indexedCarriageIds = currentIds;
                identityState = IdentityState.INDEXED;
            } else if (identityState == IdentityState.INDEXED
                    && !indexedCarriageIds.equals(currentIds)) {
                invalidateIndex();
            }
        } else if (identityState == IdentityState.UNRELIABLE) {
            identityState = indexedCarriageIds.isEmpty()
                    ? IdentityState.UNBOUND
                    : IdentityState.INDEXED;
        }
    }

    private void applyConsistMapping(TrainAssemblyChanged mapping) {
        List<UUID> before = mapping.before();
        List<UUID> after = mapping.after();
        int[] newToOld = mapping.newToOldIndex();
        if (before.size() != carriages.size() || newToOld.length != after.size()
                || (manager != null && !indexedCarriageIds.equals(before))) {
            invalidateIndex();
            return;
        }
        for (int oldIdx : newToOld) {
            if (oldIdx < -1 || oldIdx >= carriages.size()) {
                invalidateIndex();
                return;
            }
        }

        Set<AdjacentEdge> beforeEdges = new HashSet<>();
        for (int i = 0; i + 1 < before.size(); i++) {
            beforeEdges.add(new AdjacentEdge(before.get(i), before.get(i + 1)));
        }
        Set<AdjacentEdge> afterEdges = new HashSet<>();
        for (int j = 0; j + 1 < after.size(); j++) {
            afterEdges.add(new AdjacentEdge(after.get(j), after.get(j + 1)));
        }

        Map<UUID, Carriage> liveCarriagesById = new HashMap<>();
        if (manager != null && manager.getTrain() != null && manager.getTrain().carriages != null) {
            for (Carriage car : manager.getTrain().carriages) {
                UUID cid = TrainAssemblies.identity(car);
                if (cid != null) {
                    liveCarriagesById.putIfAbsent(cid, car);
                }
            }
        }

        // 1. Sever every adjacent end pair from 'before' that is no longer adjacent in 'after'.
        Set<UUID> touchedCarriageIds = new HashSet<>();
        for (int i = 0; i + 1 < before.size(); i++) {
            UUID leftId = before.get(i);
            UUID rightId = before.get(i + 1);
            if (afterEdges.contains(new AdjacentEdge(leftId, rightId))) {
                continue;
            }
            CarriageAdditionalData leftData = carriages.get(i);
            CarriageAdditionalData rightData = carriages.get(i + 1);
            settleSeveredCables(
                    leftData.ports,
                    rightData.ports,
                    liveCarriagesById.get(leftId),
                    liveCarriagesById.get(rightId)
            );
            leftData.ports.disconnect(false);
            rightData.ports.disconnect(true);
            if (leftData.hasSecondConductor()) {
                leftData.getSecondConductor().setConnected(null);
            }
            if (rightData.hasFirstConductor()) {
                rightData.getFirstConductor().setConnected(null);
            }
            touchedCarriageIds.add(leftId);
            touchedCarriageIds.add(rightId);
        }

        // 2. Reorder surviving carriages into 'after' order and place uninitialized entries for moved-in cars.
        List<CarriageAdditionalData> reordered = new ArrayList<>(after.size());
        for (int newIdx = 0; newIdx < newToOld.length; newIdx++) {
            int oldIdx = newToOld[newIdx];
            if (oldIdx >= 0) {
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
            } else {
                CarriageAdditionalData placeholder = new CarriageAdditionalData(0, 1, BlockPos.ZERO);
                placeholder.extremitiesInitialized = false;
                reordered.add(placeholder);
            }
        }

        carriages.clear();
        carriages.addAll(reordered);
        attachPorts(false);

        // 3. Rebuild mechanical adjacency only for newly adjacent, already-initialized pairs.
        // Hoses and electrical cables remain detached and never auto-revive on re-adjacency.
        for (int j = 0; j + 1 < after.size(); j++) {
            if (beforeEdges.contains(new AdjacentEdge(after.get(j), after.get(j + 1)))) {
                continue;
            }
            CarriageAdditionalData left = carriages.get(j);
            CarriageAdditionalData right = carriages.get(j + 1);
            if (!left.extremitiesInitialized || !right.extremitiesInitialized) {
                continue;
            }
            connectMechanicalJoint(left, right);
            touchedCarriageIds.add(after.get(j));
            touchedCarriageIds.add(after.get(j + 1));
        }

        // 4. Push port state updates back to any loaded entities on surviving touched carriages.
        for (int j = 0; j < after.size(); j++) {
            UUID cid = after.get(j);
            if (!touchedCarriageIds.contains(cid)) {
                continue;
            }
            Carriage car = liveCarriagesById.get(cid);
            if (car == null) {
                continue;
            }
            var ports = carriages.get(j).ports;
            car.forEachPresentEntity(
                    entity -> ports.all().forEach(fitting -> PortInteraction.update(entity, fitting)));
        }

        rebuildConductorMap();
        indexedCarriageIds = List.copyOf(after);
        identityState = IdentityState.INDEXED;
        refreshPendingCableRefundsFlag();
    }

    private static void settleSeveredCables(
            CarriagePorts left,
            CarriagePorts right,
            @Nullable Carriage leftCar,
            @Nullable Carriage rightCar
    ) {
        CarriageContraptionEntity entityA = leftCar != null ? leftCar.anyAvailableEntity() : null;
        CarriageContraptionEntity entityB = rightCar != null ? rightCar.anyAvailableEntity() : null;
        CarriageContraptionEntity dropEntity = entityA != null ? entityA : entityB;
        if (dropEntity == null
                || dropEntity.level().isClientSide
                || !(dropEntity.getContraption() instanceof CarriageContraption cc)) {
            return;
        }
        var axis = cc.getAssemblyDirection();
        for (var local : left.all()) {
            if (local.leading() || !local.port().line().electrical()) {
                continue;
            }
            var peer = right.mateOf(local);
            if (peer == null) {
                continue;
            }
            var mount = entityA != null ? local : peer;
            var pos = BlockPos.containing(dropEntity.toGlobalVector(mount.outlet(axis), 1));
            EndFittingBlock.dropCable(dropEntity.level(), pos, local.port(), peer.port());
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

        int maxCarriages = (manager != null && manager.getTrain() != null && manager.getTrain().carriages != null)
                ? manager.getTrain().carriages.size()
                : Integer.MAX_VALUE;

        // Never attach a saved index to different cars, even when the consist length still matches.
        if (manager != null && manager.getTrain() != null) {
            var ids = reliableCarriageIds(manager.getTrain());
            for (int row = 0; row < maxCarriages && nbt.contains("conductor" + row); row++) {
                var tag = nbt.getCompound("conductor" + row);
                if (tag.getBoolean("Unindexed") || tag.contains("CarriageId")
                        && (!tag.hasUUID("CarriageId") || ids == null || !tag.getUUID("CarriageId").equals(ids.get(row)))) {
                    invalidateIndex();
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
