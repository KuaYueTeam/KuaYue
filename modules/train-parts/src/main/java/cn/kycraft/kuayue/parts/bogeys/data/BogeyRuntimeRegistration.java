package cn.kycraft.kuayue.parts.bogeys.data;

import cn.kycraft.kuayue.parts.KuaYueTrainPanelModule;
import cn.kycraft.kuayue.packs.PackRuntimeIds;
import cn.kycraft.kuayue.parts.bogeys.core.CommonBogeyBlock;
import cn.kycraft.kuayue.parts.bogeys.core.CommonBogeyBlockEntity;
import cn.kycraft.kuayue.parts.bogeys.core.KuaYueBogeyProxyComposition;
import cn.kycraft.lattice.create.registration.bogey.BogeyBlockReg;
import cn.kycraft.lattice.registration.data_driven.context.RegBuildContext;
import cn.kycraft.lattice.registration.minecraft.block_entity.BlockEntityReg;
import cn.kycraft.lattice.registration.minecraft.block.BlockSupplier;
import cn.kycraft.lattice.rendering.models.mc.proxies.BlockEntityProxyDefinitions;
import java.util.List;

/**
 * Creates the shared bogey block entity registration after all data-driven blocks are known.
 */
final class BogeyRuntimeRegistration {
    private BogeyRuntimeRegistration() {
    }

    static void ensure(RegBuildContext context) {
        if (context.getMeta(BogeyDataDrivenTypes.RUNTIME,
                BogeyDataDrivenTypes.BLOCK_ENTITY) != null) {
            return;
        }
        List<BogeyBlockReg<CommonBogeyBlock>> registrations =
                context.getMeta(BogeyDataDrivenTypes.RUNTIME,
                        BogeyDataDrivenTypes.BLOCK_REGISTRATIONS);
        if (registrations == null || registrations.isEmpty()) {
            return;
        }

        BlockEntityReg<CommonBogeyBlockEntity> blockEntity =
                new BlockEntityReg<CommonBogeyBlockEntity>(
                PackRuntimeIds.BOGEY_BLOCK_ENTITY_ID.getPath(),
                reg -> (pos, state) -> new CommonBogeyBlockEntity(reg.getEntry(), pos, state)
        );
        BlockSupplier[] validBlocks = registrations.stream()
                .map(registration -> (BlockSupplier) registration::getEntry)
                .toArray(BlockSupplier[]::new);
        blockEntity.validBlocks(validBlocks);
        blockEntity.onRegistered(type -> BlockEntityProxyDefinitions.register(
                type,
                PackRuntimeIds.BOGEY_PROXY_ID,
                KuaYueBogeyProxyComposition::create
        )).setParent(KuaYueTrainPanelModule.RUNTIME_REGISTRY_GROUP);
        CommonBogeyBlock.setGlobalBlockEntityType(blockEntity::getEntry);
        context.putMeta(BogeyDataDrivenTypes.RUNTIME,
                BogeyDataDrivenTypes.BLOCK_ENTITY, blockEntity);
    }
}
