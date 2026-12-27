package cn.kycraft.kuayue.parts.core.panel.proxy;

import cn.kycraft.kuayue.parts.core.panel.TrainPanelShapes;
import cn.kycraft.kuayue.parts.core.panel.company.CompanyRegistry;
import cn.kycraft.kuayue.parts.core.panel.door.TrainDoorBlock;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.block.RenderShape;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.DoorHingeSide;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.VoxelShape;
import org.jetbrains.annotations.Nullable;

/** Train door with an authored model clip and the regular train door interaction. */
public final class TrainPanelClipDoorBlock extends TrainDoorBlock implements TrainPanelClipHost {
    private final boolean sliding;
    private final RenderShape renderShape;

    public TrainPanelClipDoorBlock(Properties properties, boolean sliding, RenderShape renderShape) {
        super(properties);
        this.sliding = sliding;
        this.renderShape = renderShape;
    }

    @Override
    public @Nullable BlockEntity newBlockEntity(BlockPos pos, BlockState state) {
        return TrainPanelClipHost.super.newBlockEntity(pos, state);
    }

    @Override
    protected RenderShape getRenderShape(BlockState state) {
        return renderShape;
    }

    @Override
    public VoxelShape getShape(BlockState state, BlockGetter level, BlockPos pos, CollisionContext context) {
        if (!sliding) return super.getShape(state, level, pos, context);
        return TrainPanelShapes.getSlidingDoorShape(state.getValue(FACING).getOpposite(),
                state.getValue(HINGE), state.getValue(OPEN));
    }

    @Override
    public BlockState generateCompanyState(Direction direction, DoorHingeSide hingeSide, boolean open) {
        if (!sliding) return super.generateCompanyState(direction, hingeSide, open);
        return CompanyRegistry.COMPANY_SLIDING_DOOR.getEntry().defaultBlockState()
                .setValue(FACING, direction)
                .setValue(HINGE, hingeSide)
                .setValue(OPEN, open);
    }
}
