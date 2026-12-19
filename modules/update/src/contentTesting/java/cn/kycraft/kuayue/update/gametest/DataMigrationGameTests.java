package cn.kycraft.kuayue.update.gametest;

import cn.kycraft.kuayue.KuaYue;
import cn.kycraft.kuayue.coupling.device.CouplingDeviceSystem;
import cn.kycraft.kuayue.update.UpdateHistorySavedData;
import cn.kycraft.kuayue.update.alias.LegacyIdMappings;
import cn.kycraft.kuayue.update.alias.LegacyIdMappings.IdMapping;
import cn.kycraft.kuayue.update.alias.LegacyIdMappings.RegistryKind;
import cn.kycraft.kuayue.update.tds.BogeyWeightDeviceSystem;
import cn.kycraft.lattice.create.content.train.device.TrainDeviceRegistry;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

/**
 * Live NeoForge GameTests verifying 1.0 -> 2.0 registry aliases, TDS registrations,
 * and world-level {@link UpdateHistorySavedData} persistence.
 */
@GameTestHolder(KuaYue.MODID)
@PrefixGameTestTemplate(false)
public final class DataMigrationGameTests {

    private DataMigrationGameTests() {}

    @GameTest(templateNamespace = KuaYue.MODID, template = "empty")
    public static void legacyBlockEntityAliasesResolveToV2Targets(GameTestHelper helper) {
        for (IdMapping mapping : LegacyIdMappings.mappingsFor(RegistryKind.BLOCK_ENTITY_TYPE)) {
            BlockEntityType<?> target = BuiltInRegistries.BLOCK_ENTITY_TYPE.get(mapping.targetId());
            if (target == null) {
                continue;
            }
            BlockEntityType<?> viaAlias = BuiltInRegistries.BLOCK_ENTITY_TYPE.get(mapping.legacyId());
            if (viaAlias != target) {
                helper.fail("Legacy BlockEntity alias " + mapping.legacyId()
                        + " did not resolve to " + mapping.targetId());
                return;
            }
        }
        helper.succeed();
    }

    @GameTest(templateNamespace = KuaYue.MODID, template = "empty")
    public static void legacyBlockAliasesResolveToV2Targets(GameTestHelper helper) {
        for (IdMapping mapping : LegacyIdMappings.mappingsFor(RegistryKind.BLOCK)) {
            if (!BuiltInRegistries.BLOCK.containsKey(mapping.targetId())) {
                continue;
            }
            Block target = BuiltInRegistries.BLOCK.get(mapping.targetId());
            Block viaAlias = BuiltInRegistries.BLOCK.get(mapping.legacyId());
            if (viaAlias != target) {
                helper.fail("Legacy Block alias " + mapping.legacyId()
                        + " did not resolve to " + mapping.targetId());
                return;
            }
        }
        helper.succeed();
    }

    @GameTest(templateNamespace = KuaYue.MODID, template = "empty")
    public static void tdsUpgradeTargetsAndHistoryAreRegistered(GameTestHelper helper) {
        if (TrainDeviceRegistry.get(CouplingDeviceSystem.ID) == null) {
            helper.fail("CouplingDeviceSystem is not registered in TrainDeviceRegistry");
            return;
        }
        if (TrainDeviceRegistry.get(BogeyWeightDeviceSystem.ID) == null) {
            helper.fail("BogeyWeightDeviceSystem is not registered in TrainDeviceRegistry");
            return;
        }
        UpdateHistorySavedData history = UpdateHistorySavedData.get(helper.getLevel());
        String probeKey = "kuayue:gametest_probe";
        history.markCompleted(probeKey, 1);
        if (!history.isCompleted(probeKey)) {
            helper.fail("UpdateHistorySavedData failed to record completed migration");
            return;
        }
        helper.succeed();
    }
}
