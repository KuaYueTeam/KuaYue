package cn.kycraft.kuayue.content.booking;

import cn.kycraft.kuayue.storage.Workstation;
import net.minecraft.core.*;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.*;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.*;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.level.*;
import net.minecraft.world.level.block.*;
import net.minecraft.world.level.block.state.*;
import net.minecraft.world.level.block.state.properties.BooleanProperty;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.shapes.*;

final class PeripheralBlock extends HorizontalDirectionalBlock implements EntityBlock {
    static final BooleanProperty INSERTED = BooleanProperty.create("inserted");
    private static final VoxelShape READER = box(5.75, 0, 5.85, 10.25, 2.61, 10.15);
    private static final VoxelShape NORTH_CARD = Shapes.or(READER, box(6.83, 1.69, 4.55, 9.17, 1.93, 6.21));
    private static final VoxelShape SOUTH_CARD = Shapes.or(READER, box(6.83, 1.69, 9.79, 9.17, 1.93, 11.45));
    private static final VoxelShape WEST_CARD = Shapes.or(READER, box(4.55, 1.69, 6.83, 6.21, 1.93, 9.17));
    private static final VoxelShape EAST_CARD = Shapes.or(READER, box(9.79, 1.69, 6.83, 11.45, 1.93, 9.17));
    private final boolean reader;

    PeripheralBlock(boolean reader) {
        super(Properties.of().strength(1.2f).noOcclusion());
        this.reader = reader;
        registerDefaultState(defaultBlockState().setValue(FACING, Direction.NORTH).setValue(INSERTED, false));
    }

    @Override protected com.mojang.serialization.MapCodec<? extends HorizontalDirectionalBlock> codec() {
        return simpleCodec(p -> new PeripheralBlock(reader));
    }
    @Override protected void createBlockStateDefinition(StateDefinition.Builder<Block,BlockState> b) { b.add(FACING, INSERTED); }
    @Override public BlockState getStateForPlacement(BlockPlaceContext c) {
        if (TicketOfficeComputer.occupiedByTower(c.getLevel(), c.getClickedPos())) return null;
        return defaultBlockState().setValue(FACING, c.getHorizontalDirection().getOpposite());
    }
    @Override public OfficeDevice newBlockEntity(BlockPos pos, BlockState state) { return new OfficeDevice(pos, state); }
    @Override protected VoxelShape getShape(BlockState state, BlockGetter level, BlockPos pos, CollisionContext context) {
        if (!reader) return box(1,0,1,15,10,15);
        if (!state.getValue(INSERTED)) return READER;
        return switch (state.getValue(FACING)) {
            case SOUTH -> SOUTH_CARD;
            case EAST -> EAST_CARD;
            case WEST -> WEST_CARD;
            default -> NORTH_CARD;
        };
    }

    @Override protected ItemInteractionResult useItemOn(ItemStack item, BlockState state, Level level,
            BlockPos pos, Player player, InteractionHand hand, BlockHitResult hit) {
        if (reader && item.getItem() instanceof Workstation.Card card) {
            if (level.getBlockEntity(pos) instanceof OfficeDevice machine && machine.card().isEmpty()
                    && !level.isClientSide) {
                card.initialize(item);
                machine.slots.setItem(0, item.split(1));
                level.setBlockAndUpdate(pos, state.setValue(INSERTED, true));
            }
            return ItemInteractionResult.sidedSuccess(level.isClientSide);
        }
        return ItemInteractionResult.PASS_TO_DEFAULT_BLOCK_INTERACTION;
    }

    @Override protected InteractionResult useWithoutItem(BlockState state, Level level, BlockPos pos,
            Player player, BlockHitResult hit) {
        if (player instanceof ServerPlayer p && level.getBlockEntity(pos) instanceof OfficeDevice device) {
            if (!reader) PrinterMenu.open(p, device);
            else if (!device.card().isEmpty() && player.getMainHandItem().isEmpty()) {
                player.setItemInHand(InteractionHand.MAIN_HAND, device.slots.removeItem(0, 1));
                level.setBlockAndUpdate(pos, state.setValue(INSERTED, false));
            } else {
                var host = device.linkedHost();
                player.displayClientMessage(Component.literal(host == null
                        ? "请用数据连接线缆连接至电脑"
                        : "已连接电脑 " + host.getBlockPos().toShortString() + " · 请插入 LKJ 卡"), true);
            }
        }
        return InteractionResult.sidedSuccess(level.isClientSide);
    }

    @Override protected void onRemove(BlockState state, Level level, BlockPos pos, BlockState next, boolean moving) {
        if (!next.is(this) && level.getBlockEntity(pos) instanceof OfficeDevice device && !level.isClientSide) {
            Containers.dropContents(level, pos, device.slots);
            device.unlinkAll();
        }
        super.onRemove(state, level, pos, next, moving);
    }
}
