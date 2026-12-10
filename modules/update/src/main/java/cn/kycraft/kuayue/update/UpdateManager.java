package cn.kycraft.kuayue.update;

import cn.kycraft.kuayue.coupling.TrainExtensionSystem;
import cn.kycraft.kuayue.coupling.conductor.Conductable;
import cn.kycraft.kuayue.coupling.conductor.ConductorLocation;
import cn.kycraft.kuayue.coupling.device.CouplingDeviceSystem;
import cn.kycraft.kuayue.update.legacy.LegacyBogeyAdditionalData;
import cn.kycraft.kuayue.update.legacy.LegacyTrainExtensionData;
import cn.kycraft.kuayue.update.legacy.LegacyTrainExtensionData.LegacyCooldownData;
import cn.kycraft.kuayue.update.legacy.LegacyTrainExtensionData.LegacyTrainAdditionalData;
import cn.kycraft.kuayue.update.tds.BogeyAdditionalDataToTdsUpgrader;
import cn.kycraft.kuayue.update.tds.BogeyWeightDeviceSystem;
import cn.kycraft.kuayue.update.tds.TrainAdditionalDataToTdsUpgrader;
import com.mojang.logging.LogUtils;
import com.simibubi.create.Create;
import com.simibubi.create.content.trains.entity.Train;
import net.createmod.catnip.data.Couple;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtAccounter;
import net.minecraft.nbt.NbtIo;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.storage.LevelResource;
import org.slf4j.Logger;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Collection;
import java.util.Map;
import java.util.UUID;

/**
 * Central coordinator for KuaYue 1.0 -> 2.0 data model upgrades.
 */
public final class UpdateManager {

    private static final Logger LOGGER = LogUtils.getLogger();

    private static final UpdateManager INSTANCE = new UpdateManager();

    private final TrainAdditionalDataToTdsUpgrader trainUpgrader = new TrainAdditionalDataToTdsUpgrader();
    private final BogeyAdditionalDataToTdsUpgrader bogeyUpgrader = new BogeyAdditionalDataToTdsUpgrader();

    private UpdateManager() {}

    public static UpdateManager getInstance() {
        return INSTANCE;
    }

    public TrainAdditionalDataToTdsUpgrader trainUpgrader() {
        return trainUpgrader;
    }

    public BogeyAdditionalDataToTdsUpgrader bogeyUpgrader() {
        return bogeyUpgrader;
    }

    /**
     * Runs all automatic world-level 1.0 -> 2.0 upgrades when a server finishes starting.
     */
    public void runServerUpgrades(MinecraftServer server) {
        ServerLevel overworld = server.overworld();
        if (overworld == null) {
            return;
        }
        UpdateHistorySavedData history = UpdateHistorySavedData.get(overworld);
        if (!history.isCompleted(TrainAdditionalDataToTdsUpgrader.ID)) {
            int migrated = migrateLegacyTrainExtensionStore(server);
            history.markCompleted(TrainAdditionalDataToTdsUpgrader.ID, migrated);
        }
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
     * and restores active uncoupling cooldowns.
     */
    public int applyLegacyTrainExtensionData(
            LegacyTrainExtensionData legacyData,
            Map<UUID, Train> trains
    ) {
        int migrated = 0;
        for (Map.Entry<UUID, LegacyTrainAdditionalData> entry : legacyData.trains().entrySet()) {
            Train train = trains.get(entry.getKey());
            if (train == null) {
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
            trainUpgrader.applyToSystem(entry.getValue(), device, Create.RAILWAYS);
            migrated++;
        }

        // Restore uncoupling cooldowns for migrated trains.
        TrainExtensionSystem runtimeSystem = TrainExtensionSystem.getInstance();
        for (LegacyCooldownData cooldown : legacyData.cooldowns()) {
            Train trainA = trains.get(cooldown.locA().trainId());
            Train trainB = trains.get(cooldown.locB().trainId());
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
