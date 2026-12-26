package cn.kycraft.kuayue.overhead_line.pantograph.entity;

import cn.kycraft.kuayue.overhead_line.OverheadLineModule;
import cn.kycraft.kuayue.overhead_line.pantograph.block.PantographBlock;
import cn.kycraft.lattice.registration.minecraft.block_entity.BlockEntityReg;

/**
 * Block entity type of the HXD3D pantograph, registered under the overhead-line registry group.
 * The block entity renderer is registered separately by the client package.
 */
public final class PantographBlockEntities {
    /** Registry id {@code kuayue:pantograph}, independent of the block id. */
    public static final BlockEntityReg<PantographBlockEntity> PANTOGRAPH_ENTITY =
            BlockEntityReg.of("pantograph", PantographBlockEntity::new)
                    .validBlocks((id, block) -> block instanceof PantographBlock)
                    .setParent(OverheadLineModule.REGISTRY_GROUP);

    private PantographBlockEntities() {
    }

    /** Class initialization entry point used by the compatibility bootstrap. */
    public static void touch() {
        // Referencing the static field above performs the registration into the parent group.
        if (PANTOGRAPH_ENTITY == null) {
            throw new IllegalStateException("pantograph block entity registration was not created");
        }
    }
}
