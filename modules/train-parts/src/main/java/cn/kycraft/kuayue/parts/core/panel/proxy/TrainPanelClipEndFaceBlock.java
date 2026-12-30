package cn.kycraft.kuayue.parts.core.panel.proxy;

import cn.kycraft.kuayue.parts.core.panel.EndFaceBlock;
import cn.kycraft.kuayue.parts.core.panel.TrainPanelProperties;
import cn.kycraft.kuayue.parts.core.panel.TrainPanelShapes;
import cn.kycraft.kuayue.parts.core.panel.window.TrainOpenableWindowBlock;
import net.minecraft.core.BlockPos;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.RenderShape;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.block.state.properties.DoorHingeSide;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.VoxelShape;
import org.jetbrains.annotations.Nullable;

/** End face with a fixed frame and an authored door clip mounted by the proxy entity. */
public class TrainPanelClipEndFaceBlock extends EndFaceBlock implements TrainPanelClipHost {
    public TrainPanelClipEndFaceBlock(Properties properties, TrainPanelProperties.DoorType doorType) {
        super(properties, doorType);
    }

    @Override
    public @Nullable BlockEntity newBlockEntity(BlockPos pos, BlockState state) {
        return TrainPanelClipHost.super.newBlockEntity(pos, state);
    }

    @Override
    protected RenderShape getRenderShape(BlockState state) {
        return RenderShape.ENTITYBLOCK_ANIMATED;
    }

    public static final class DoubleRotate extends TrainPanelClipEndFaceBlock {
        public DoubleRotate(Properties properties, TrainPanelProperties.DoorType doorType) {
            super(properties, doorType);
            registerDefaultState(defaultBlockState().setValue(BlockStateProperties.DOOR_HINGE, DoorHingeSide.LEFT));
        }

        @Override
        protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) {
            super.createBlockStateDefinition(builder.add(BlockStateProperties.DOOR_HINGE));
        }

        @Override
        public @Nullable BlockState getStateForPlacement(BlockPlaceContext context) {
            BlockState state = super.getStateForPlacement(context);
            return state == null ? null : state.setValue(BlockStateProperties.DOOR_HINGE,
                    TrainOpenableWindowBlock.getHinge(context));
        }

        @Override
        public VoxelShape getShape(BlockState state, BlockGetter level, BlockPos pos, CollisionContext context) {
            return TrainPanelShapes.getDoubleRotateDoorCloseShape(state.getValue(BlockStateProperties.DOOR_HINGE),
                    state.getValue(FACING).getOpposite());
        }

        @Override
        public VoxelShape getCollisionShape(BlockState state, BlockGetter level, BlockPos pos, CollisionContext context) {
            return TrainPanelShapes.getDoubleRotateDoorShape(state.getValue(OPEN),
                    state.getValue(BlockStateProperties.DOOR_HINGE), state.getValue(FACING).getOpposite());
        }
    }
}
