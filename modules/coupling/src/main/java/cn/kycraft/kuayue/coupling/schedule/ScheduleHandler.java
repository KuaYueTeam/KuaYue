package cn.kycraft.kuayue.coupling.schedule;

import cn.kycraft.kuayue.spi.coupling.ScheduleTracker;
import cn.kycraft.lattice.create.compat.createconsist.TrainAssemblies;
import com.simibubi.create.content.trains.entity.Carriage;
import com.simibubi.create.content.trains.entity.Train;
import com.simibubi.create.content.trains.schedule.Schedule;
import com.simibubi.create.content.trains.schedule.ScheduleRuntime;
import net.createmod.catnip.data.Pair;
import net.createmod.catnip.nbt.NBTHelper;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.RegistryAccess;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import java.util.WeakHashMap;
import java.util.function.IntFunction;

/**
 * Tracks schedule carriage ownership across train merges, divides, and world persistence.
 *
 * <p>When two trains that both carry schedules are coupled, the retained train keeps its active
 * schedule while the attached train's full {@link ScheduleRuntime} state is suspended on its owning
 * carriage and automatically restored when that carriage separates into a train without an active
 * schedule.
 */
public final class ScheduleHandler {

    public static final String SCHEDULE_OWNER_TAG = "kuayue_schedule_owner";
    public static final String SCHEDULE_OWNER_ID_TAG = "kuayue_schedule_owner_id";
    public static final String SUSPENDED_SCHEDULES_TAG = "kuayue_suspended_schedules";

    private static final int PREDICTION_TBD = -1;

    private static final ScheduleHandler INSTANCE = new ScheduleHandler();

    /**
     * Associates a schedule payload with its owning carriage index and optional stable carriage UUID.
     */
    public record ScheduleSlot<T>(
            int ownerCarriageIndex,
            @Nullable UUID ownerCarriageId,
            T payload
    ) {
        public ScheduleSlot {
            Objects.requireNonNull(payload, "payload");
        }

        public ScheduleSlot<T> withOwner(int nextIndex, @Nullable UUID nextCarriageId) {
            return new ScheduleSlot<>(nextIndex, nextCarriageId, payload);
        }
    }

    /**
     * Pure consist-level schedule state: at most one active schedule plus zero or more suspended
     * schedules owned by individual carriages.
     */
    public record ConsistScheduleState<T>(
            @Nullable ScheduleSlot<T> active,
            List<ScheduleSlot<T>> suspended
    ) {
        public ConsistScheduleState {
            suspended = suspended == null ? List.of() : List.copyOf(suspended);
        }
    }

    /**
     * Immutable snapshot of a suspended {@link ScheduleRuntime} bound to an owning carriage.
     */
    public record SuspendedSchedule(
            int ownerCarriageIndex,
            @Nullable UUID ownerCarriageId,
            Schedule schedule,
            boolean autoSchedule,
            boolean paused,
            boolean completed,
            int currentEntry,
            ScheduleRuntime.State state,
            List<Integer> conditionProgress,
            List<CompoundTag> conditionContext,
            String currentTitle,
            List<Integer> predictionTicks
    ) {
        public SuspendedSchedule {
            Objects.requireNonNull(schedule, "schedule");
            state = state == null || state == ScheduleRuntime.State.IN_TRANSIT
                    ? ScheduleRuntime.State.PRE_TRANSIT
                    : state;
            conditionProgress = conditionProgress == null ? List.of() : List.copyOf(conditionProgress);
            if (conditionContext == null || conditionContext.isEmpty()) {
                conditionContext = List.of();
            } else {
                List<CompoundTag> copies = new ArrayList<>(conditionContext.size());
                for (CompoundTag ctx : conditionContext) {
                    copies.add(ctx == null ? new CompoundTag() : ctx.copy());
                }
                conditionContext = List.copyOf(copies);
            }
            currentTitle = currentTitle == null ? "" : currentTitle;
            predictionTicks = predictionTicks == null ? List.of() : List.copyOf(predictionTicks);
        }

        public SuspendedSchedule withOwner(int nextIndex, @Nullable UUID nextCarriageId) {
            return new SuspendedSchedule(
                    nextIndex,
                    nextCarriageId,
                    schedule,
                    autoSchedule,
                    paused,
                    completed,
                    currentEntry,
                    state,
                    conditionProgress,
                    conditionContext,
                    currentTitle,
                    predictionTicks
            );
        }

        public static @Nullable SuspendedSchedule capture(
                @Nullable ScheduleRuntime runtime,
                int ownerCarriageIndex,
                @Nullable UUID ownerCarriageId
        ) {
            if (runtime == null || runtime.getSchedule() == null) {
                return null;
            }
            return new SuspendedSchedule(
                    ownerCarriageIndex,
                    ownerCarriageId,
                    runtime.getSchedule(),
                    runtime.isAutoSchedule,
                    runtime.paused,
                    runtime.completed,
                    Math.max(0, runtime.currentEntry),
                    runtime.state,
                    runtime.conditionProgress,
                    runtime.conditionContext,
                    runtime.currentTitle,
                    runtime.predictionTicks
            );
        }

        public CompoundTag write(HolderLookup.Provider registries) {
            CompoundTag tag = new CompoundTag();
            tag.putInt("OwnerIndex", ownerCarriageIndex);
            if (ownerCarriageId != null) {
                tag.putUUID("OwnerCarriageId", ownerCarriageId);
            }
            CompoundTag runtimeTag = new CompoundTag();
            runtimeTag.putInt("CurrentEntry", currentEntry);
            runtimeTag.putBoolean("AutoSchedule", autoSchedule);
            runtimeTag.putBoolean("Paused", paused);
            runtimeTag.putBoolean("Completed", completed);
            runtimeTag.put("Schedule", schedule.write(registries));
            NBTHelper.writeEnum(runtimeTag, "State", state);
            runtimeTag.putIntArray("ConditionProgress", conditionProgress);
            runtimeTag.put("ConditionContext", NBTHelper.writeCompoundList(conditionContext, CompoundTag::copy));
            runtimeTag.putIntArray("TransitTimes", predictionTicks);
            runtimeTag.putString("CurrentTitle", currentTitle);
            tag.put("Runtime", runtimeTag);
            return tag;
        }

        public static @Nullable SuspendedSchedule read(CompoundTag tag, HolderLookup.Provider registries) {
            if (tag == null || !tag.contains("Runtime", Tag.TAG_COMPOUND)) {
                return null;
            }
            CompoundTag runtimeTag = tag.getCompound("Runtime");
            if (!runtimeTag.contains("Schedule", Tag.TAG_COMPOUND)) {
                return null;
            }
            Schedule parsed = Schedule.fromTag(registries, runtimeTag.getCompound("Schedule"));
            if (parsed == null) {
                return null;
            }
            int ownerIndex = Math.max(0, tag.getInt("OwnerIndex"));
            UUID ownerCarriageId = tag.hasUUID("OwnerCarriageId") ? tag.getUUID("OwnerCarriageId") : null;
            int entry = Math.max(0, runtimeTag.getInt("CurrentEntry"));
            boolean auto = runtimeTag.getBoolean("AutoSchedule");
            boolean paused = runtimeTag.getBoolean("Paused");
            boolean completed = runtimeTag.getBoolean("Completed");
            ScheduleRuntime.State state = NBTHelper.readEnum(runtimeTag, "State", ScheduleRuntime.State.class);

            List<Integer> progress = new ArrayList<>();
            for (int v : runtimeTag.getIntArray("ConditionProgress")) {
                progress.add(v);
            }
            List<CompoundTag> context = new ArrayList<>();
            NBTHelper.iterateCompoundList(
                    runtimeTag.getList("ConditionContext", Tag.TAG_COMPOUND),
                    c -> context.add(c.copy())
            );
            List<Integer> predictions = new ArrayList<>();
            int[] readTransits = runtimeTag.getIntArray("TransitTimes");
            int entryCount = parsed.entries != null ? parsed.entries.size() : 0;
            for (int i = 0; i < entryCount; i++) {
                predictions.add(readTransits.length == entryCount ? readTransits[i] : PREDICTION_TBD);
            }
            String title = runtimeTag.getString("CurrentTitle");
            return new SuspendedSchedule(
                    ownerIndex,
                    ownerCarriageId,
                    parsed,
                    auto,
                    paused,
                    completed,
                    entry,
                    state,
                    progress,
                    context,
                    title,
                    predictions
            );
        }
    }

    private record Placement(boolean onNewTrain, int carriageIndex, @Nullable UUID carriageId) {}

    private final Map<Train, Integer> fallbackOwnerIndices = Collections.synchronizedMap(new WeakHashMap<>());
    private final Map<Train, UUID> activeOwnerCarriageIds = Collections.synchronizedMap(new WeakHashMap<>());
    private final Map<Train, List<SuspendedSchedule>> suspendedSchedules =
            Collections.synchronizedMap(new WeakHashMap<>());

    private ScheduleHandler() {}

    public static ScheduleHandler get() {
        return INSTANCE;
    }

    /**
     * Pure merge transition for consist schedules. Remaps active and suspended schedules across both
     * trains; when both trains carry an active schedule, the attached active schedule is suspended
     * on its mapped owning carriage rather than discarded.
     */
    public static <T> ConsistScheduleState<T> mergeStates(
            ConsistScheduleState<T> loco,
            ConsistScheduleState<T> attached,
            boolean isLocoHead,
            boolean shouldReverseCarriages,
            int oldLocoSize,
            int oldAttachedSize,
            IntFunction<@Nullable UUID> mergedCarriageIdResolver
    ) {
        ScheduleSlot<T> mergedActive = null;
        if (loco.active() != null) {
            int mapped = mapLocoIndex(loco.active().ownerCarriageIndex(), isLocoHead, oldAttachedSize);
            UUID resolvedId = mergedCarriageIdResolver.apply(mapped);
            mergedActive = loco.active().withOwner(
                    mapped, resolvedId != null ? resolvedId : loco.active().ownerCarriageId()
            );
        }

        List<ScheduleSlot<T>> mergedSuspended = new ArrayList<>();
        for (ScheduleSlot<T> entry : loco.suspended()) {
            int mapped = mapLocoIndex(entry.ownerCarriageIndex(), isLocoHead, oldAttachedSize);
            UUID resolvedId = mergedCarriageIdResolver.apply(mapped);
            mergedSuspended.add(entry.withOwner(
                    mapped, resolvedId != null ? resolvedId : entry.ownerCarriageId()
            ));
        }
        for (ScheduleSlot<T> entry : attached.suspended()) {
            int mapped = mapAttachedIndex(
                    entry.ownerCarriageIndex(), isLocoHead, shouldReverseCarriages, oldLocoSize, oldAttachedSize
            );
            UUID resolvedId = mergedCarriageIdResolver.apply(mapped);
            mergedSuspended.add(entry.withOwner(
                    mapped, resolvedId != null ? resolvedId : entry.ownerCarriageId()
            ));
        }

        if (attached.active() != null) {
            int mapped = mapAttachedIndex(
                    attached.active().ownerCarriageIndex(), isLocoHead, shouldReverseCarriages, oldLocoSize, oldAttachedSize
            );
            UUID resolvedId = mergedCarriageIdResolver.apply(mapped);
            ScheduleSlot<T> mappedAttached = attached.active().withOwner(
                    mapped, resolvedId != null ? resolvedId : attached.active().ownerCarriageId()
            );
            if (mergedActive != null) {
                mergedSuspended.add(mappedAttached);
            } else {
                mergedActive = mappedAttached;
            }
        }
        return new ConsistScheduleState<>(mergedActive, mergedSuspended);
    }

    /**
     * Pure divide transition for consist schedules. Partitions active and suspended schedules
     * between the retained train and split train using carriage UUID matching with {@code splitIndex}
     * fallback, and promotes a suspended schedule onto any resulting half that has no active schedule.
     */
    public static <T> Pair<ConsistScheduleState<T>, ConsistScheduleState<T>> divideStates(
            ConsistScheduleState<T> original,
            int splitIndex,
            List<@Nullable UUID> keptCarriageIds,
            List<@Nullable UUID> splitCarriageIds
    ) {
        ScheduleSlot<T> keptActive = null;
        ScheduleSlot<T> splitActive = null;
        if (original.active() != null) {
            Placement placement = resolvePlacement(
                    keptCarriageIds,
                    splitCarriageIds,
                    original.active().ownerCarriageIndex(),
                    original.active().ownerCarriageId(),
                    splitIndex
            );
            ScheduleSlot<T> remapped = original.active().withOwner(placement.carriageIndex(), placement.carriageId());
            if (placement.onNewTrain()) {
                splitActive = remapped;
            } else {
                keptActive = remapped;
            }
        }

        List<ScheduleSlot<T>> keptSuspended = new ArrayList<>();
        List<ScheduleSlot<T>> splitSuspended = new ArrayList<>();
        for (ScheduleSlot<T> entry : original.suspended()) {
            Placement placement = resolvePlacement(
                    keptCarriageIds,
                    splitCarriageIds,
                    entry.ownerCarriageIndex(),
                    entry.ownerCarriageId(),
                    splitIndex
            );
            ScheduleSlot<T> remapped = entry.withOwner(placement.carriageIndex(), placement.carriageId());
            if (placement.onNewTrain()) {
                splitSuspended.add(remapped);
            } else {
                keptSuspended.add(remapped);
            }
        }

        if (keptActive == null && !keptSuspended.isEmpty()) {
            keptActive = keptSuspended.remove(0);
        }
        if (splitActive == null && !splitSuspended.isEmpty()) {
            splitActive = splitSuspended.remove(0);
        }

        return Pair.of(
                new ConsistScheduleState<>(keptActive, keptSuspended),
                new ConsistScheduleState<>(splitActive, splitSuspended)
        );
    }

    public void attachScheduleToCarriage(Train train, int carriageIndex) {
        attachScheduleToCarriage(train, carriageIndex, resolveCarriageId(train, carriageIndex));
    }

    private void attachScheduleToCarriage(Train train, int carriageIndex, @Nullable UUID explicitCarriageId) {
        if (train == null) {
            return;
        }
        if (train instanceof ScheduleTracker tracker) {
            tracker.kuayue$setScheduleOwnerIndex(carriageIndex);
        } else if (carriageIndex >= 0) {
            fallbackOwnerIndices.put(train, carriageIndex);
        } else {
            fallbackOwnerIndices.remove(train);
        }
        if (carriageIndex >= 0) {
            UUID resolved = resolveCarriageId(train, carriageIndex);
            UUID finalId = resolved != null ? resolved : explicitCarriageId;
            if (finalId != null) {
                activeOwnerCarriageIds.put(train, finalId);
            } else {
                activeOwnerCarriageIds.remove(train);
            }
        } else {
            activeOwnerCarriageIds.remove(train);
        }
    }

    public int getScheduleOwner(Train train) {
        if (train == null) {
            return -1;
        }
        if (train instanceof ScheduleTracker tracker) {
            return tracker.kuayue$getScheduleOwnerIndex();
        }
        Integer fallback = fallbackOwnerIndices.get(train);
        return fallback != null ? fallback : -1;
    }

    public @Nullable UUID getScheduleOwnerCarriageId(Train train) {
        if (train == null) {
            return null;
        }
        return activeOwnerCarriageIds.get(train);
    }

    public void detachSchedule(Train train) {
        attachScheduleToCarriage(train, -1, null);
    }

    public boolean isScheduleAttached(Train train) {
        return getScheduleOwner(train) >= 0 && train.runtime.getSchedule() != null;
    }

    /**
     * Returns an unmodifiable snapshot of schedules currently suspended on {@code train}.
     */
    public List<SuspendedSchedule> getSuspendedSchedules(@Nullable Train train) {
        if (train == null) {
            return List.of();
        }
        List<SuspendedSchedule> list = suspendedSchedules.get(train);
        return list == null || list.isEmpty() ? List.of() : List.copyOf(list);
    }

    /**
     * Records a newly assigned schedule on {@code carriageIndex} and clears any stale suspended
     * schedule belonging to that same carriage.
     */
    public void onScheduleAssigned(@Nullable Train train, int carriageIndex) {
        if (train == null || carriageIndex < 0) {
            return;
        }
        UUID carriageId = resolveCarriageId(train, carriageIndex);
        attachScheduleToCarriage(train, carriageIndex, carriageId);
        List<SuspendedSchedule> existing = suspendedSchedules.get(train);
        if (existing != null && !existing.isEmpty()) {
            List<SuspendedSchedule> filtered = new ArrayList<>(existing.size());
            for (SuspendedSchedule entry : existing) {
                boolean sameCarriage = carriageId != null && entry.ownerCarriageId() != null
                        ? carriageId.equals(entry.ownerCarriageId())
                        : entry.ownerCarriageIndex() == carriageIndex;
                if (!sameCarriage) {
                    filtered.add(entry);
                }
            }
            setSuspendedSchedules(train, filtered);
        }
    }

    public void clearTrain(@Nullable Train train) {
        if (train == null) {
            return;
        }
        fallbackOwnerIndices.remove(train);
        activeOwnerCarriageIds.remove(train);
        suspendedSchedules.remove(train);
    }

    public void clearRuntimeState() {
        fallbackOwnerIndices.clear();
        activeOwnerCarriageIds.clear();
        suspendedSchedules.clear();
    }

    public void transferSchedule(Train from, Train to, int targetCarriageIndex) {
        transferSchedule(from, to, targetCarriageIndex, resolveCarriageId(to, targetCarriageIndex));
    }

    private void transferSchedule(
            Train from,
            Train to,
            int targetCarriageIndex,
            @Nullable UUID targetCarriageId
    ) {
        if (from == null || to == null || from.runtime.getSchedule() == null) {
            return;
        }
        UUID effectiveCarriageId = targetCarriageId != null
                ? targetCarriageId
                : getScheduleOwnerCarriageId(from);
        SuspendedSchedule snapshot = SuspendedSchedule.capture(
                from.runtime,
                targetCarriageIndex,
                effectiveCarriageId
        );
        from.runtime.discardSchedule();
        detachSchedule(from);
        if (snapshot != null) {
            restoreToRuntime(to, snapshot, targetCarriageIndex, effectiveCarriageId);
        }
    }

    private void restoreToRuntime(
            Train to,
            SuspendedSchedule snapshot,
            int targetCarriageIndex,
            @Nullable UUID targetCarriageId
    ) {
        Schedule schedule = snapshot.schedule();
        to.runtime.setSchedule(schedule, snapshot.autoSchedule());
        int entryCount = schedule.entries != null ? schedule.entries.size() : 0;
        to.runtime.currentEntry = entryCount > 0
                ? Math.max(0, Math.min(snapshot.currentEntry(), entryCount - 1))
                : 0;
        to.runtime.paused = snapshot.paused();
        to.runtime.completed = snapshot.completed();
        to.runtime.state = snapshot.state() == ScheduleRuntime.State.IN_TRANSIT
                ? ScheduleRuntime.State.PRE_TRANSIT
                : snapshot.state();
        to.runtime.currentTitle = snapshot.currentTitle();
        to.runtime.conditionProgress = new ArrayList<>(snapshot.conditionProgress());
        List<CompoundTag> restoredContext = new ArrayList<>(snapshot.conditionContext().size());
        for (CompoundTag ctx : snapshot.conditionContext()) {
            restoredContext.add(ctx.copy());
        }
        to.runtime.conditionContext = restoredContext;
        List<Integer> predictions = new ArrayList<>(entryCount);
        for (int i = 0; i < entryCount; i++) {
            predictions.add(i < snapshot.predictionTicks().size()
                    ? snapshot.predictionTicks().get(i)
                    : PREDICTION_TBD);
        }
        to.runtime.predictionTicks = predictions;
        attachScheduleToCarriage(to, targetCarriageIndex, targetCarriageId);
    }

    public void handleMerge(
            Train loco,
            Train attached,
            boolean isLocoHead,
            boolean shouldReverseCarriages,
            int oldLocoSize,
            int oldAttachedSize
    ) {
        if (loco == null || attached == null) {
            return;
        }
        boolean locoHadActive = loco.runtime.getSchedule() != null;
        boolean attachedHadActive = attached.runtime.getSchedule() != null;

        ConsistScheduleState<SuspendedSchedule> locoState = captureState(loco);
        ConsistScheduleState<SuspendedSchedule> attachedState = captureState(attached);

        ConsistScheduleState<SuspendedSchedule> merged = mergeStates(
                locoState,
                attachedState,
                isLocoHead,
                shouldReverseCarriages,
                oldLocoSize,
                oldAttachedSize,
                idx -> resolveCarriageId(loco, idx)
        );

        if (locoHadActive) {
            // Keep loco's live runtime intact and update its mapped owner index/UUID.
            if (merged.active() != null) {
                attachScheduleToCarriage(
                        loco, merged.active().ownerCarriageIndex(), merged.active().ownerCarriageId()
                );
            }
            if (attachedHadActive) {
                attached.runtime.discardSchedule();
                detachSchedule(attached);
            }
        } else if (merged.active() != null) {
            attached.runtime.discardSchedule();
            detachSchedule(attached);
            restoreToRuntime(
                    loco,
                    merged.active().payload(),
                    merged.active().ownerCarriageIndex(),
                    merged.active().ownerCarriageId()
            );
        }

        setSuspendedSchedules(loco, unwrapSlots(merged.suspended()));
        clearTrain(attached);
    }

    public void handleDivide(Train original, Train newTrain, int splitIndex) {
        if (original == null || newTrain == null) {
            return;
        }
        Schedule originalActiveSchedule = original.runtime.getSchedule();
        ConsistScheduleState<SuspendedSchedule> prior = captureState(original);
        if (prior.active() == null && prior.suspended().isEmpty()) {
            return;
        }

        Pair<ConsistScheduleState<SuspendedSchedule>, ConsistScheduleState<SuspendedSchedule>> divided =
                divideStates(
                        prior,
                        splitIndex,
                        carriageIdsOf(original),
                        carriageIdsOf(newTrain)
                );

        ConsistScheduleState<SuspendedSchedule> kept = divided.getFirst();
        ConsistScheduleState<SuspendedSchedule> split = divided.getSecond();

        boolean activeMovedToNewTrain = originalActiveSchedule != null
                && (kept.active() == null || kept.active().payload().schedule() != originalActiveSchedule);

        if (activeMovedToNewTrain) {
            original.runtime.discardSchedule();
            detachSchedule(original);
        }

        if (kept.active() != null) {
            if (!activeMovedToNewTrain && originalActiveSchedule != null) {
                attachScheduleToCarriage(
                        original, kept.active().ownerCarriageIndex(), kept.active().ownerCarriageId()
                );
            } else {
                restoreToRuntime(
                        original,
                        kept.active().payload(),
                        kept.active().ownerCarriageIndex(),
                        kept.active().ownerCarriageId()
                );
            }
        }

        if (split.active() != null) {
            restoreToRuntime(
                    newTrain,
                    split.active().payload(),
                    split.active().ownerCarriageIndex(),
                    split.active().ownerCarriageId()
            );
        }

        setSuspendedSchedules(original, unwrapSlots(kept.suspended()));
        setSuspendedSchedules(newTrain, unwrapSlots(split.suspended()));
    }

    private ConsistScheduleState<SuspendedSchedule> captureState(Train train) {
        ScheduleSlot<SuspendedSchedule> activeSlot = null;
        if (train.runtime.getSchedule() != null) {
            int owner = getScheduleOwner(train);
            if (owner < 0) {
                owner = 0;
            }
            UUID ownerId = getScheduleOwnerCarriageId(train);
            if (ownerId == null) {
                ownerId = resolveCarriageId(train, owner);
            }
            SuspendedSchedule snapshot = SuspendedSchedule.capture(train.runtime, owner, ownerId);
            if (snapshot != null) {
                activeSlot = new ScheduleSlot<>(owner, ownerId, snapshot);
            }
        }
        List<SuspendedSchedule> currentSuspended = getSuspendedSchedules(train);
        List<ScheduleSlot<SuspendedSchedule>> slots = new ArrayList<>(currentSuspended.size());
        for (SuspendedSchedule entry : currentSuspended) {
            slots.add(new ScheduleSlot<>(entry.ownerCarriageIndex(), entry.ownerCarriageId(), entry));
        }
        return new ConsistScheduleState<>(activeSlot, slots);
    }

    private static List<SuspendedSchedule> unwrapSlots(List<ScheduleSlot<SuspendedSchedule>> slots) {
        if (slots.isEmpty()) {
            return List.of();
        }
        List<SuspendedSchedule> list = new ArrayList<>(slots.size());
        for (ScheduleSlot<SuspendedSchedule> slot : slots) {
            list.add(slot.payload().withOwner(slot.ownerCarriageIndex(), slot.ownerCarriageId()));
        }
        return list;
    }

    public void saveScheduleHolder(Train train, CompoundTag tag) {
        saveScheduleHolder(train, tag, RegistryAccess.EMPTY);
    }

    public void saveScheduleHolder(Train train, CompoundTag tag, @Nullable HolderLookup.Provider registries) {
        if (train == null || tag == null) {
            return;
        }
        HolderLookup.Provider provider = registries != null ? registries : RegistryAccess.EMPTY;
        int owner = getScheduleOwner(train);
        if (owner >= 0) {
            tag.putInt(SCHEDULE_OWNER_TAG, owner);
            UUID ownerId = getScheduleOwnerCarriageId(train);
            if (ownerId == null) {
                ownerId = resolveCarriageId(train, owner);
            }
            if (ownerId != null) {
                tag.putUUID(SCHEDULE_OWNER_ID_TAG, ownerId);
            }
        }
        List<SuspendedSchedule> suspended = getSuspendedSchedules(train);
        if (!suspended.isEmpty()) {
            ListTag list = new ListTag();
            for (SuspendedSchedule entry : suspended) {
                list.add(entry.write(provider));
            }
            tag.put(SUSPENDED_SCHEDULES_TAG, list);
        }
    }

    public void readScheduleHolder(Train train, CompoundTag tag) {
        readScheduleHolder(train, tag, RegistryAccess.EMPTY);
    }

    public void readScheduleHolder(Train train, CompoundTag tag, @Nullable HolderLookup.Provider registries) {
        if (train == null || tag == null) {
            return;
        }
        HolderLookup.Provider provider = registries != null ? registries : RegistryAccess.EMPTY;
        if (tag.contains(SCHEDULE_OWNER_TAG)) {
            int owner = tag.getInt(SCHEDULE_OWNER_TAG);
            UUID ownerId = tag.hasUUID(SCHEDULE_OWNER_ID_TAG) ? tag.getUUID(SCHEDULE_OWNER_ID_TAG) : null;
            attachScheduleToCarriage(train, owner, ownerId);
        } else {
            detachSchedule(train);
        }

        if (tag.contains(SUSPENDED_SCHEDULES_TAG, Tag.TAG_LIST)) {
            ListTag list = tag.getList(SUSPENDED_SCHEDULES_TAG, Tag.TAG_COMPOUND);
            List<SuspendedSchedule> restored = new ArrayList<>(list.size());
            for (int i = 0; i < list.size(); i++) {
                SuspendedSchedule entry = SuspendedSchedule.read(list.getCompound(i), provider);
                if (entry != null) {
                    restored.add(entry);
                }
            }
            setSuspendedSchedules(train, restored);
        } else {
            suspendedSchedules.remove(train);
        }
    }

    private void setSuspendedSchedules(Train train, List<SuspendedSchedule> list) {
        if (list == null || list.isEmpty()) {
            suspendedSchedules.remove(train);
        } else {
            suspendedSchedules.put(train, new ArrayList<>(list));
        }
    }

    public static int mapLocoIndex(int oldIndex, boolean isLocoHead, int oldAttachedSize) {
        return isLocoHead ? oldIndex + oldAttachedSize : oldIndex;
    }

    public static int mapAttachedIndex(
            int oldIndex,
            boolean isLocoHead,
            boolean shouldReverseCarriages,
            int oldLocoSize,
            int oldAttachedSize
    ) {
        int mapped = shouldReverseCarriages ? (oldAttachedSize - 1 - oldIndex) : oldIndex;
        return isLocoHead ? mapped : (oldLocoSize + mapped);
    }

    private static Placement resolvePlacement(
            List<@Nullable UUID> keptCarriageIds,
            List<@Nullable UUID> splitCarriageIds,
            int priorIndex,
            @Nullable UUID carriageId,
            int splitIndex
    ) {
        if (carriageId != null) {
            int origIdx = keptCarriageIds.indexOf(carriageId);
            if (origIdx >= 0) {
                return new Placement(false, origIdx, carriageId);
            }
            int newIdx = splitCarriageIds.indexOf(carriageId);
            if (newIdx >= 0) {
                return new Placement(true, newIdx, carriageId);
            }
        }
        if (priorIndex > splitIndex) {
            int target = Math.max(0, priorIndex - splitIndex - 1);
            if (!splitCarriageIds.isEmpty()) {
                target = Math.min(target, splitCarriageIds.size() - 1);
            }
            UUID resolvedId = target >= 0 && target < splitCarriageIds.size() ? splitCarriageIds.get(target) : null;
            return new Placement(true, target, resolvedId != null ? resolvedId : carriageId);
        }
        int target = Math.max(0, priorIndex);
        if (!keptCarriageIds.isEmpty()) {
            target = Math.min(target, keptCarriageIds.size() - 1);
        }
        UUID resolvedId = target >= 0 && target < keptCarriageIds.size() ? keptCarriageIds.get(target) : null;
        return new Placement(false, target, resolvedId != null ? resolvedId : carriageId);
    }

    private static List<@Nullable UUID> carriageIdsOf(@Nullable Train train) {
        if (train == null || train.carriages == null || train.carriages.isEmpty()) {
            return List.of();
        }
        List<@Nullable UUID> ids = new ArrayList<>(train.carriages.size());
        for (Carriage carriage : train.carriages) {
            ids.add(carriage != null ? TrainAssemblies.identity(carriage) : null);
        }
        return ids;
    }

    private static @Nullable UUID resolveCarriageId(@Nullable Train train, int index) {
        if (train == null || train.carriages == null || index < 0 || index >= train.carriages.size()) {
            return null;
        }
        Carriage carriage = train.carriages.get(index);
        return carriage != null ? TrainAssemblies.identity(carriage) : null;
    }
}
