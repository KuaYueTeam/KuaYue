package cn.kycraft.kuayue.update;

import cn.kycraft.kuayue.content.tech_tree.PlayerProgress;
import cn.kycraft.kuayue.content.tech_tree.UnlockState;
import cn.kycraft.kuayue.content.tech_tree.net.TechTreePushes;
import cn.kycraft.kuayue.coupling.TrainExtensionSystem;
import cn.kycraft.kuayue.coupling.conductor.Conductable;
import cn.kycraft.kuayue.coupling.conductor.ConductorLocation;
import cn.kycraft.kuayue.coupling.device.CouplingDeviceSystem;
import cn.kycraft.kuayue.update.blueprint.BlueprintItemStackUpgrader;
import cn.kycraft.kuayue.update.blueprint.BlueprintTableUpgrader;
import cn.kycraft.kuayue.update.legacy.LegacyBogeyAdditionalData;
import cn.kycraft.kuayue.update.legacy.LegacyBogeyExtensionReloadListener;
import cn.kycraft.kuayue.update.legacy.LegacyTechTreePlayerData;
import cn.kycraft.kuayue.update.legacy.LegacyTechTreePlayerData.LegacyPlayerProgress;
import cn.kycraft.kuayue.update.legacy.LegacyTrainExtensionData;
import cn.kycraft.kuayue.update.legacy.LegacyTrainExtensionData.LegacyCooldownData;
import cn.kycraft.kuayue.update.legacy.LegacyTrainExtensionData.LegacyTrainAdditionalData;
import cn.kycraft.kuayue.update.parts.TrainPartBlockEntityUpgrader;
import cn.kycraft.kuayue.update.signage.EditablePanelToSignageUpgrader;
import cn.kycraft.kuayue.update.tds.BogeyAdditionalDataToTdsUpgrader;
import cn.kycraft.kuayue.update.tds.BogeyWeightDeviceSystem;
import cn.kycraft.kuayue.update.tds.TrainAdditionalDataToTdsUpgrader;
import cn.kycraft.kuayue.update.techtree.TechTreePlayerDataUpgrader;
import com.mojang.logging.LogUtils;
import com.simibubi.create.Create;
import com.simibubi.create.content.trains.entity.Carriage;
import com.simibubi.create.content.trains.entity.CarriageBogey;
import com.simibubi.create.content.trains.entity.Train;
import net.createmod.catnip.data.Couple;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtAccounter;
import net.minecraft.nbt.NbtIo;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.storage.LevelResource;
import org.jetbrains.annotations.Nullable;
import org.slf4j.Logger;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Central coordinator for KuaYue 1.0 -> 2.0 data model upgrades.
 */
public final class UpdateManager {

    private static final Logger LOGGER = LogUtils.getLogger();

    private static final UpdateManager INSTANCE = new UpdateManager();

    private final TrainAdditionalDataToTdsUpgrader trainUpgrader = new TrainAdditionalDataToTdsUpgrader();
    private final BogeyAdditionalDataToTdsUpgrader bogeyUpgrader = new BogeyAdditionalDataToTdsUpgrader();
    private final TechTreePlayerDataUpgrader techTreeUpgrader = new TechTreePlayerDataUpgrader();
    private final EditablePanelToSignageUpgrader signageUpgrader = new EditablePanelToSignageUpgrader();
    private final TrainPartBlockEntityUpgrader trainPartBlockEntityUpgrader = new TrainPartBlockEntityUpgrader();
    private final BlueprintTableUpgrader blueprintTableUpgrader = new BlueprintTableUpgrader();
    private final LegacyBogeyExtensionReloadListener bogeyReloadListener = new LegacyBogeyExtensionReloadListener();

    private final AtomicBoolean pendingBogeyRebind = new AtomicBoolean(false);
    private final Map<UUID, LegacyPlayerProgress> pendingLegacyTechTreePlayers = new ConcurrentHashMap<>();

    private UpdateManager() {
        bogeyReloadListener.setOnReloaded(() -> pendingBogeyRebind.set(true));
    }

    public static UpdateManager getInstance() {
        return INSTANCE;
    }

    public TrainAdditionalDataToTdsUpgrader trainUpgrader() {
        return trainUpgrader;
    }

    public BogeyAdditionalDataToTdsUpgrader bogeyUpgrader() {
        return bogeyUpgrader;
    }

    public TechTreePlayerDataUpgrader techTreeUpgrader() {
        return techTreeUpgrader;
    }

    public EditablePanelToSignageUpgrader signageUpgrader() {
        return signageUpgrader;
    }

    public TrainPartBlockEntityUpgrader trainPartBlockEntityUpgrader() {
        return trainPartBlockEntityUpgrader;
    }

    public BlueprintTableUpgrader blueprintTableUpgrader() {
        return blueprintTableUpgrader;
    }

    public BlueprintItemStackUpgrader blueprintItemUpgrader() {
        return blueprintTableUpgrader.itemUpgrader();
    }

    public LegacyBogeyExtensionReloadListener bogeyReloadListener() {
        return bogeyReloadListener;
    }

    /**
     * Runs all automatic world-level P0 1.0 -> 2.0 upgrades when a server finishes starting.
     */
    public void runServerUpgrades(MinecraftServer server) {
        ServerLevel overworld = server.overworld();
        if (overworld == null) {
            return;
        }
        UpdateHistorySavedData history = UpdateHistorySavedData.get(overworld);

        // P0 #1: TrainAdditionalData (train_extension_store.dat) -> TDS CouplingDeviceSystem
        if (!history.isCompleted(TrainAdditionalDataToTdsUpgrader.ID)) {
            int migrated = migrateLegacyTrainExtensionStore(server);
            history.markCompleted(TrainAdditionalDataToTdsUpgrader.ID, migrated);
        }

        // P0 #2: BogeyAdditionalData (bogey_extension/*.json) -> TDS BogeyWeightDeviceSystem
        if (!history.isCompleted(BogeyAdditionalDataToTdsUpgrader.ID) && !bogeyReloadListener.isEmpty()) {
            int migrated = bindLoadedBogeyDataToTrains(Create.RAILWAYS.trains);
            history.markCompleted(BogeyAdditionalDataToTdsUpgrader.ID, migrated);
        }

        // P0 #3: Pre-load legacy tech_tree_data.dat so each player is migrated on login (and evicted once migrated)
        pendingLegacyTechTreePlayers.clear();
        LegacyTechTreePlayerData legacyTechTree = loadLegacyTechTreeStore(server);
        if (legacyTechTree != null) {
            pendingLegacyTechTreePlayers.putAll(legacyTechTree.players());
        }
    }

    /**
     * Clears per-server cached legacy snapshots and reload state on server stop to prevent cross-world leakage.
     */
    public void onServerStopped() {
        pendingLegacyTechTreePlayers.clear();
        bogeyReloadListener.clear();
        pendingBogeyRebind.set(false);
    }

    /**
     * Flushes a pending {@code /reload} rebind onto all live trains on the server main thread.
     * Newly assembled trains are bound reactively via {@link BogeyWeightDeviceSystem#initializeServer}
     * and {@link BogeyWeightDeviceSystem#onConsistObserved} instead of periodic tick polling.
     */
    public void onServerTick(MinecraftServer server) {
        if (!pendingBogeyRebind.compareAndSet(true, false)) {
            return;
        }
        if (!bogeyReloadListener.isEmpty()) {
            bindLoadedBogeyDataToTrains(Create.RAILWAYS.trains, true);
        }
    }

    /**
     * Migrates a single player's KuaYue 1.0 tech tree progress into their 2.0 {@code kuayue:tech_tree}
     * attachment on login (idempotent per player UUID, evicting the cached entry once migrated).
     */
    public boolean migratePlayerTechTreeOnLogin(ServerPlayer player) {
        LegacyPlayerProgress legacy = pendingLegacyTechTreePlayers.get(player.getUUID());
        if (legacy == null) {
            if (!pendingLegacyTechTreePlayers.isEmpty()) {
                LOGGER.debug(
                        "No legacy KuaYue 1.0 tech tree entry matched player {} (UUID={}); {} pending legacy player records remain.",
                        player.getGameProfile().getName(),
                        player.getUUID(),
                        pendingLegacyTechTreePlayers.size()
                );
            }
            return false;
        }
        ServerLevel overworld = player.server.overworld();
        if (overworld == null) {
            return false;
        }
        UpdateHistorySavedData history = UpdateHistorySavedData.get(overworld);
        String recordKey = TechTreePlayerDataUpgrader.ID + ":" + player.getUUID();
        if (history.isCompleted(recordKey)) {
            pendingLegacyTechTreePlayers.remove(player.getUUID());
            return false;
        }
        UnlockState target = PlayerProgress.of(player);
        techTreeUpgrader.mergeInto(legacy, target);
        player.setData(PlayerProgress.type(), target);
        TechTreePushes.send(player);
        history.markCompleted(recordKey, legacy.unlockedNodes().size());
        pendingLegacyTechTreePlayers.remove(player.getUUID());
        LOGGER.info(
                "Migrated and synced KuaYue 1.0 tech tree progress for player {} ({} nodes, {} groups).",
                player.getGameProfile().getName(),
                legacy.unlockedNodes().size(),
                legacy.unlockedGroups().size()
        );
        return true;
    }

    /**
     * Reads KuaYue 1.0's {@code tech_tree_data.dat} from Overworld and dimension data directories if present.
     */
    public @Nullable LegacyTechTreePlayerData loadLegacyTechTreeStore(MinecraftServer server) {
        Path worldRoot = server.getWorldPath(LevelResource.ROOT);
        String fileName = LegacyTechTreePlayerData.LEGACY_SAVED_DATA_KEY + ".dat";
        List<Path> candidates = List.of(
                worldRoot.resolve("data").resolve(fileName),
                worldRoot.resolve("DIM-1").resolve("data").resolve(fileName),
                worldRoot.resolve("DIM1").resolve("data").resolve(fileName)
        );
        Map<UUID, LegacyPlayerProgress> merged = new LinkedHashMap<>();
        for (Path legacyFile : candidates) {
            if (!Files.isRegularFile(legacyFile)) {
                continue;
            }
            try {
                CompoundTag fileTag = NbtIo.readCompressed(legacyFile, NbtAccounter.unlimitedHeap());
                CompoundTag dataTag = fileTag.contains("data") ? fileTag.getCompound("data") : fileTag;
                LegacyTechTreePlayerData parsed = LegacyTechTreePlayerData.fromTag(dataTag);
                merged.putAll(parsed.players());
                LOGGER.info("Loaded {} legacy KuaYue 1.0 tech tree player records from {}.",
                        parsed.players().size(), legacyFile);
            } catch (IOException e) {
                LOGGER.error("Failed to read legacy KuaYue 1.0 tech_tree_data.dat at {}", legacyFile, e);
            }
        }
        return merged.isEmpty() ? null : new LegacyTechTreePlayerData(merged);
    }

    /**
     * Reads KuaYue 1.0's {@code data/train_extension_store.dat} (if present) and migrates each train's
     * {@code TrainAdditionalData} into its 2.0 TDS {@link CouplingDeviceSystem}.
     */
    public int migrateLegacyTrainExtensionStore(MinecraftServer server) {
        Path legacyFile = server.getWorldPath(LevelResource.ROOT)
                .resolve("data")
                .resolve(LegacyTrainExtensionData.LEGACY_SAVED_DATA_KEY + ".dat");
        if (!Files.isRegularFile(legacyFile)) {
            return 0;
        }
        try {
            CompoundTag fileTag = NbtIo.readCompressed(legacyFile, NbtAccounter.unlimitedHeap());
            CompoundTag dataTag = fileTag.contains("data") ? fileTag.getCompound("data") : fileTag;
            LegacyTrainExtensionData legacyData = LegacyTrainExtensionData.fromTag(dataTag);
            int migrated = applyLegacyTrainExtensionData(legacyData, Create.RAILWAYS.trains);
            LOGGER.info("Migrated {} KuaYue 1.0 TrainAdditionalData entries into TDS CouplingDeviceSystem.", migrated);
            return migrated;
        } catch (IOException e) {
            LOGGER.error("Failed to read legacy KuaYue 1.0 train_extension_store.dat at {}", legacyFile, e);
            return 0;
        }
    }

    /**
     * Applies parsed 1.0 {@link LegacyTrainExtensionData} onto live 2.0 trains' {@link CouplingDeviceSystem}
     * and restores active uncoupling cooldowns, safely skipping non-existent trains and out-of-bounds carriages.
     */
    public int applyLegacyTrainExtensionData(
            LegacyTrainExtensionData legacyData,
            Map<UUID, Train> trains
    ) {
        int migrated = 0;
        for (Map.Entry<UUID, LegacyTrainAdditionalData> entry : legacyData.trains().entrySet()) {
            Train train = trains.get(entry.getKey());
            if (train == null || train.carriages == null || train.carriages.isEmpty()) {
                LOGGER.debug("Skipping legacy coupling data for non-existent or empty train {}.", entry.getKey());
                continue;
            }
            CouplingDeviceSystem device = CouplingDeviceSystem.getOrCreate(train);
            if (device == null) {
                continue;
            }
            if (!device.getCarriages().isEmpty()) {
                // Already populated in 2.0 TDS; do not overwrite.
                continue;
            }
            try {
                if (trainUpgrader.applyToSystemSafely(
                        entry.getValue(),
                        device,
                        Create.RAILWAYS,
                        train.carriages.size(),
                        trains.keySet()
                )) {
                    migrated++;
                }
            } catch (RuntimeException e) {
                LOGGER.error("Failed to migrate legacy coupling data for train {}; skipping to avoid save crash.",
                        entry.getKey(), e);
            }
        }

        // Restore uncoupling cooldowns for migrated trains, guarding against stale trains / out-of-bounds carriages.
        TrainExtensionSystem runtimeSystem = TrainExtensionSystem.getInstance();
        for (LegacyCooldownData cooldown : legacyData.cooldowns()) {
            Train trainA = trains.get(cooldown.locA().trainId());
            Train trainB = trains.get(cooldown.locB().trainId());
            if (trainA == null || trainB == null
                    || trainA.carriages == null || trainB.carriages == null
                    || cooldown.locA().carriageIndex() < 0
                    || cooldown.locA().carriageIndex() >= trainA.carriages.size()
                    || cooldown.locB().carriageIndex() < 0
                    || cooldown.locB().carriageIndex() >= trainB.carriages.size()) {
                continue;
            }
            CouplingDeviceSystem devA = CouplingDeviceSystem.get(trainA);
            CouplingDeviceSystem devB = CouplingDeviceSystem.get(trainB);
            if (devA == null || devB == null) {
                continue;
            }
            ConductorLocation locA = new ConductorLocation(
                    cooldown.locA().trainId(),
                    cooldown.locA().carriageIndex(),
                    cooldown.locA().leading()
            );
            ConductorLocation locB = new ConductorLocation(
                    cooldown.locB().trainId(),
                    cooldown.locB().carriageIndex(),
                    cooldown.locB().leading()
            );
            Conductable condA = devA.getConductorAt(locA);
            Conductable condB = devB.getConductorAt(locB);
            if (condA != null && condB != null) {
                TrainExtensionSystem.ConductorCooldownInfo info =
                        new TrainExtensionSystem.ConductorCooldownInfo(condA, condB);
                info.checkInterval = cooldown.checkInterval();
                runtimeSystem.getConductorsCoolingDown().put(Couple.create(locA, locB), info);
            }
        }
        return migrated;
    }

    /**
     * Inspects all live trains' bogeys and binds matching 1.0 {@code bogey_extension/*.json} entries
     * into each train's 2.0 TDS {@link BogeyWeightDeviceSystem} (only for trains not yet populated).
     */
    public int bindLoadedBogeyDataToTrains(Map<UUID, Train> trains) {
        return bindLoadedBogeyDataToTrains(trains, false);
    }

    /**
     * Inspects all live trains' bogeys and binds matching 1.0 {@code bogey_extension/*.json} entries
     * into each train's 2.0 TDS {@link BogeyWeightDeviceSystem}.
     *
     * @param forceRefresh when {@code true} (e.g. after {@code /reload}), overwrites existing entries
     *                     with the newly reloaded definitions.
     */
    public int bindLoadedBogeyDataToTrains(Map<UUID, Train> trains, boolean forceRefresh) {
        if (bogeyReloadListener.isEmpty()) {
            return 0;
        }
        int migratedTrains = 0;
        for (Train train : trains.values()) {
            if (bindLoadedBogeyDataToTrain(train, forceRefresh)) {
                migratedTrains++;
            }
        }
        if (migratedTrains > 0) {
            LOGGER.info("Bound legacy 1.0 bogey_extension data into TDS BogeyWeightDeviceSystem for {} trains (forceRefresh={}).",
                    migratedTrains, forceRefresh);
        }
        return migratedTrains;
    }

    /**
     * Inspects a single train's bogeys and binds matching 1.0 {@code bogey_extension/*.json} entries
     * into its 2.0 TDS {@link BogeyWeightDeviceSystem}.
     */
    public boolean bindLoadedBogeyDataToTrain(Train train, boolean forceRefresh) {
        if (train == null || bogeyReloadListener.isEmpty()) {
            return false;
        }
        BogeyWeightDeviceSystem device = BogeyWeightDeviceSystem.getOrCreate(train);
        if (device == null || (!forceRefresh && !device.getEntries().isEmpty())) {
            return false;
        }
        Map<BogeyWeightDeviceSystem.BogeyKey, LegacyBogeyAdditionalData> matched = new LinkedHashMap<>();
        for (Carriage carriage : train.carriages) {
            for (CarriageBogey bogey : carriage.bogeys) {
                if (bogey == null || bogey.getStyle() == null || bogey.getSize() == null) {
                    continue;
                }
                ResourceLocation styleId = bogey.getStyle().id;
                ResourceLocation sizeId = bogey.getSize().id();
                LegacyBogeyAdditionalData legacy = bogeyReloadListener.get(styleId, sizeId);
                if (legacy != null) {
                    matched.put(new BogeyWeightDeviceSystem.BogeyKey(styleId, sizeId), legacy);
                }
            }
        }
        if (matched.isEmpty()) {
            return false;
        }
        bogeyUpgrader.applyToSystem(matched.values(), device);
        return true;
    }

    /**
     * Resolves matching loaded 1.0 {@code bogey_extension/*.json} entries for a set of bogey keys
     * and applies them to a target {@link BogeyWeightDeviceSystem}.
     */
    public boolean bindBogeyKeysToSystem(
            Collection<BogeyWeightDeviceSystem.BogeyKey> bogeyKeys,
            BogeyWeightDeviceSystem target,
            boolean forceRefresh
    ) {
        if (bogeyReloadListener.isEmpty() || (!forceRefresh && !target.getEntries().isEmpty())) {
            return false;
        }
        List<LegacyBogeyAdditionalData> matched = bogeyKeys.stream()
                .map(key -> bogeyReloadListener.get(key.styleId(), key.sizeId()))
                .filter(java.util.Objects::nonNull)
                .toList();
        if (matched.isEmpty()) {
            return false;
        }
        bogeyUpgrader.applyToSystem(matched, target);
        return true;
    }

    /**
     * Migrates 1.0 {@code BogeyAdditionalData} entries onto a live train's 2.0 TDS {@link BogeyWeightDeviceSystem}.
     */
    public boolean migrateBogeyDataToTrain(Train train, Collection<LegacyBogeyAdditionalData> legacyEntries) {
        BogeyWeightDeviceSystem device = BogeyWeightDeviceSystem.getOrCreate(train);
        if (device == null) {
            return false;
        }
        bogeyUpgrader.applyToSystem(legacyEntries, device);
        return true;
    }
}
