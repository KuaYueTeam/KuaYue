package cn.kycraft.kuayue.driving;

import cn.kycraft.lattice.registration.lattice.equipment.DeviceContainerReg;
import com.simibubi.create.content.equipment.wrench.IWrenchable;

import net.minecraft.core.*;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.item.context.*;
import net.minecraft.world.level.*;
import net.minecraft.world.level.block.*;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.*;
import net.minecraft.world.level.block.state.properties.*;

public final class CabBlock extends Block implements EntityBlock, IWrenchable, DeviceContainer {
    public static final DirectionProperty FACING = BlockStateProperties.HORIZONTAL_FACING;
    public static final IntegerProperty OFFSET = IntegerProperty.create("effect_offset", 0, 15);

    public CabBlock(Properties properties) {
        super(properties);
        registerDefaultState(
                defaultBlockState().setValue(FACING, Direction.NORTH).setValue(OFFSET, 0));
    }

    @Override
    protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> b) {
        b.add(FACING, OFFSET);
    }

    @Override
    public BlockState getStateForPlacement(BlockPlaceContext c) {
        return defaultBlockState().setValue(FACING, c.getHorizontalDirection().getOpposite());
    }

    @Override
    protected BlockState rotate(BlockState s, Rotation r) {
        return s.setValue(FACING, r.rotate(s.getValue(FACING)));
    }

    @Override
    protected BlockState mirror(BlockState s, Mirror m) {
        return s.rotate(m.getRotation(s.getValue(FACING)));
    }

    @Override
    protected RenderShape getRenderShape(BlockState s) {
        return RenderShape.ENTITYBLOCK_ANIMATED;
    }

    @Override
    public BlockEntity newBlockEntity(BlockPos p, BlockState s) {
        return new CabBlockEntity(p, s);
    }

    @Override
    public <T extends BlockEntity> net.minecraft.world.level.block.entity.BlockEntityTicker<T> getTicker(
            Level level, BlockState state, net.minecraft.world.level.block.entity.BlockEntityType<T> type) {
        if (!(level instanceof net.minecraft.server.level.ServerLevel server)) return null;
        return (world, pos, block, entity) -> {
            if (entity instanceof CabBlockEntity cab && cab.devices().needsWorldTick()
                    && cn.kycraft.lattice.create.compat.drive.ExternalTrainCarriers.ownership(entity) == null
                    && cab.devices().worldTick(server, pos)) cab.setChanged();
        };
    }

    @Override
    public InteractionResult onWrenched(BlockState s, UseOnContext c) {
        if (c.getClickedFace() == Direction.UP) return IWrenchable.super.onWrenched(s, c);
        c.getLevel().setBlock(c.getClickedPos(), s.cycle(OFFSET), 3);
        return InteractionResult.SUCCESS;
    }

    @Override
    protected net.minecraft.world.InteractionResult useWithoutItem(
            BlockState state,
            net.minecraft.world.level.Level level,
            BlockPos pos,
            net.minecraft.world.entity.player.Player player,
            net.minecraft.world.phys.BlockHitResult hit) {
        if (player instanceof net.minecraft.server.level.ServerPlayer server)
            EquipmentMenu.open(server, pos);
        return net.minecraft.world.InteractionResult.sidedSuccess(level.isClientSide);
    }

    @Override
    protected void onPlace(BlockState state, net.minecraft.world.level.Level level, BlockPos pos,
            BlockState old, boolean moving) {
        super.onPlace(state, level, pos, old, moving);
        EquipmentBlock.notifyPlacement(state, level, pos, old, moving);
    }

    @Override
    protected void onRemove(
            BlockState state,
            net.minecraft.world.level.Level level,
            BlockPos pos,
            BlockState next,
            boolean moving) {
        if (!state.is(next.getBlock())
                && !moving
                && !level.isClientSide
                && level.getBlockEntity(pos) instanceof DeviceContainerEntity container) {
            EquipmentBlock.detachFromCarrier(container);
            if (container instanceof CabBlockEntity cab && cab.state.keyed()) {
                Block.popResource(level, pos, DriverKey.stack(cab.state, level.registryAccess()));
                cab.state.key = null;
            }
            for (int slot = 0; slot < container.devices().size(); slot++)
                net.minecraft.world.level.block.Block.popResource(
                        level, pos, container.devices().remove(slot));
        }
        super.onRemove(state, level, pos, next, moving);
    }

    @Override
    public DeviceContainerReg deviceLayout() { return LAYOUT; }

    public static final DeviceContainerReg LAYOUT = CabState.LAYOUT;

    @Override
    public boolean controls() {
        return true;
    }
}
