package cn.kycraft.kuayue.parts.core.panel.door;

import cn.kycraft.lattice.create.interaction.ContraptionShapeProvider;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BooleanProperty;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.VoxelShape;
import org.jetbrains.annotations.Nullable;

/** A door whose authoritative open state can also be changed on a moving structure. */
public interface OpenableTrainDoor extends ContraptionShapeProvider {
    BooleanProperty doorOpenProperty();

    /**
     * Selects the open property targeted by a player click at {@code hitLocation} (in block
     * coordinates for {@code pos}, world or contraption-local). Multi-leaf doors override this.
     */
    default BooleanProperty doorOpenPropertyForHit(
            BlockState state,
            BlockPos pos,
            @Nullable Vec3 hitLocation
    ) {
        return doorOpenProperty();
    }

    default boolean hasDoor() {
        return true;
    }

    static boolean isDoor(Block block) {
        return block instanceof OpenableTrainDoor door && door.hasDoor();
    }

    @Override
    default VoxelShape getContraptionShape(BlockState state, BlockGetter localBlocks, BlockPos localPos) {
        return state.getShape(localBlocks, localPos);
    }
}
