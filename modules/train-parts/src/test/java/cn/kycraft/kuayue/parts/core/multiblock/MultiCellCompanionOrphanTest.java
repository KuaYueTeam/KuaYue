package cn.kycraft.kuayue.parts.core.multiblock;

import cn.kycraft.kuayue.parts.locomotives.jy.JYContraptionOutriggerFixtures;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.material.FluidState;
import net.minecraft.world.level.material.Fluids;
import net.minecraft.world.phys.shapes.CollisionContext;
import org.jetbrains.annotations.Nullable;
import org.junit.jupiter.api.Test;

import java.util.HashMap;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class MultiCellCompanionOrphanTest {

    @Test
    void companionOwnedByBlockWithoutMultiCellBecomesOrphanedAndEmpty() {
        BlockPos parentPos = new BlockPos(10, 64, 10);
        BlockPos companionPos = parentPos.west();
        BlockState parentState = BuiltInRegistries.BLOCK
                .get(ResourceLocation.parse("kuayue:dfh2_louver_lower_door_multicell"))
                .defaultBlockState()
                .setValue(BlockStateProperties.HORIZONTAL_FACING, Direction.NORTH);
        BlockState companionState = MultiCellRegistry.MULTI_CELL_COMPANION.getEntry().defaultBlockState();
        MultiCellCompanionBlockEntity companionEntity =
                new MultiCellCompanionBlockEntity(companionPos, companionState);
        companionEntity.setParentOffset(parentPos.subtract(companionPos));

        StubBlockGetter level = new StubBlockGetter();
        level.blocks.put(parentPos, parentState);
        level.blocks.put(companionPos, companionState);
        level.entities.put(companionPos, companionEntity);

        assertFalse(MultiCellCompanionBlock.isActivelyOwned(level, companionPos));
        assertFalse(MultiCellCompanionBlock.isValidParentCell(level, companionPos));
        assertTrue(companionState.getShape(level, companionPos, CollisionContext.empty()).isEmpty());
    }

    @Test
    void companionOwnedByActiveMultiCellParentRemainsOwned() {
        BlockPos parentPos = new BlockPos(10, 64, 10);
        BlockPos companionPos = parentPos.above();
        BlockState parentState = JYContraptionOutriggerFixtures.outrigger
                .defaultBlockState()
                .setValue(BlockStateProperties.HORIZONTAL_FACING, Direction.NORTH);
        BlockState companionState = MultiCellRegistry.MULTI_CELL_COMPANION.getEntry().defaultBlockState();
        MultiCellCompanionBlockEntity companionEntity =
                new MultiCellCompanionBlockEntity(companionPos, companionState);
        companionEntity.setParentOffset(parentPos.subtract(companionPos));

        StubBlockGetter level = new StubBlockGetter();
        level.blocks.put(parentPos, parentState);
        level.blocks.put(companionPos, companionState);
        level.entities.put(companionPos, companionEntity);

        assertTrue(MultiCellCompanionBlock.isActivelyOwned(level, companionPos));
        assertTrue(MultiCellCompanionBlock.isValidParentCell(level, companionPos));
    }

    private static final class StubBlockGetter implements BlockGetter {
        final Map<BlockPos, BlockState> blocks = new HashMap<>();
        final Map<BlockPos, BlockEntity> entities = new HashMap<>();

        @Override
        public @Nullable BlockEntity getBlockEntity(BlockPos pos) {
            return entities.get(pos);
        }

        @Override
        public BlockState getBlockState(BlockPos pos) {
            return blocks.getOrDefault(pos, Blocks.AIR.defaultBlockState());
        }

        @Override
        public FluidState getFluidState(BlockPos pos) {
            return Fluids.EMPTY.defaultFluidState();
        }

        @Override
        public int getHeight() {
            return 384;
        }

        @Override
        public int getMinBuildHeight() {
            return -64;
        }
    }
}
