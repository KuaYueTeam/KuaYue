package cn.kycraft.kuayue.content.booking;

import cn.kycraft.kuayue.storage.SoftwareReg;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.CreativeModeTabs;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.HorizontalDirectionalBlock;
import net.minecraft.world.level.block.Mirror;
import net.minecraft.world.level.block.Rotation;
import net.minecraft.world.level.block.state.BlockBehaviour;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.Shapes;
import net.minecraft.world.phys.shapes.VoxelShape;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.event.BuildCreativeModeTabContentsEvent;
import net.neoforged.neoforge.registries.DeferredBlock;
import net.neoforged.neoforge.registries.DeferredItem;
import net.neoforged.neoforge.registries.DeferredRegister;

public final class TicketOfficeComputer extends HorizontalDirectionalBlock implements net.minecraft.world.level.block.EntityBlock {
    private static final VoxelShape[] SHAPES = new VoxelShape[4];
    static {
        for (Direction facing : Direction.Plane.HORIZONTAL) {
            SHAPES[facing.get2DDataValue()] = Shapes.or(
                    rotatedBox(facing, 0, 0, -8, 12, 14, -2), // Tower
                    rotatedBox(facing, 7, 0, 5, 11, 1, 11), // Monitor base
                    rotatedBox(facing, 9, 1, 7, 10, 5, 9), // Stand
                    rotatedBox(facing, 8, 2, 1.5, 9, 12, 14.5), // CRT face
                    rotatedBox(facing, 9, 5, 4, 11, 10, 12), // CRT back
                    rotatedBox(facing, 2, 0, 1, 6, 0.5, 11), // Keyboard
                    rotatedBox(facing, 3, 0, 12.5, 5, 0.75, 14)); // Mouse
        }
    }

    private static final String ID = "computer";
    private static final DeferredRegister.Blocks BLOCKS = DeferredRegister.createBlocks("kuayue");
    private static final DeferredRegister.Items ITEMS = DeferredRegister.createItems("kuayue");
    public static final DeferredBlock<TicketOfficeComputer> BLOCK =
            BLOCKS.registerBlock(ID, TicketOfficeComputer::new, BlockBehaviour.Properties.of().strength(1.2f).noOcclusion());
    private static final DeferredItem<BlockItem> ITEM = ITEMS.registerSimpleBlockItem(BLOCK);

    static void register(IEventBus bus) {
        BLOCKS.register(bus);
        ITEMS.register(bus);
        bus.addListener((BuildCreativeModeTabContentsEvent event) -> {
            if (event.getTabKey().equals(CreativeModeTabs.FUNCTIONAL_BLOCKS)) event.accept(ITEM.get());
        });
    }

    private TicketOfficeComputer(Properties properties) {
        super(properties);
        registerDefaultState(stateDefinition.any().setValue(FACING, Direction.WEST));
    }

    @Override protected com.mojang.serialization.MapCodec<? extends HorizontalDirectionalBlock> codec() {
        return simpleCodec(TicketOfficeComputer::new);
    }

    @Override protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) {
        builder.add(FACING);
    }

    @Override public BlockState getStateForPlacement(BlockPlaceContext context) {
        var level = context.getLevel();
        var pos = context.getClickedPos();
        var facing = context.getHorizontalDirection().getOpposite();
        var tower = pos.relative(facing.getClockWise());
        if (!level.hasChunkAt(tower) || occupiedByTower(level, pos) || occupiedByTower(level, tower)
                || level.getBlockState(tower).is(ComputerHardware.RACK.get())
                || level.getBlockEntity(tower) instanceof OfficeDevice) return null;
        return defaultBlockState().setValue(FACING, facing);
    }

    static boolean occupiedByTower(Level level, BlockPos pos) {
        for (var facing : Direction.Plane.HORIZONTAL) {
            var monitor = pos.relative(facing.getCounterClockWise());
            if (!level.hasChunkAt(monitor)) continue;
            var state = level.getBlockState(monitor);
            if (state.is(BLOCK.get()) && state.getValue(FACING) == facing) return true;
        }
        return false;
    }

    @Override protected BlockState rotate(BlockState state, Rotation rotation) {
        return state.setValue(FACING, rotation.rotate(state.getValue(FACING)));
    }

    @Override protected BlockState mirror(BlockState state, Mirror mirror) {
        return rotate(state, mirror.getRotation(state.getValue(FACING)));
    }

    @Override protected VoxelShape getShape(BlockState state, BlockGetter level, BlockPos pos, CollisionContext context) {
        return SHAPES[state.getValue(FACING).get2DDataValue()];
    }

    private static VoxelShape rotatedBox(Direction facing, double x1, double y1, double z1,
                                         double x2, double y2, double z2) {
        return switch (facing) {
            case NORTH -> box(16 - z2, y1, x1, 16 - z1, y2, x2);
            case EAST -> box(16 - x2, y1, 16 - z2, 16 - x1, y2, 16 - z1);
            case SOUTH -> box(z1, y1, 16 - x2, z2, y2, 16 - x1);
            default -> box(x1, y1, z1, x2, y2, z2);
        };
    }

    @Override protected void tick(BlockState state, net.minecraft.server.level.ServerLevel level,
            BlockPos pos, net.minecraft.util.RandomSource random) {
        if (level.getBlockEntity(pos) instanceof OfficeDevice pc) ComputerNetwork.gameTick(pc);
    }

    @Override public OfficeDevice newBlockEntity(BlockPos pos, BlockState state) { return new OfficeDevice(pos, state); }

    @Override public void setPlacedBy(Level level, BlockPos pos, BlockState state,
                                       net.minecraft.world.entity.LivingEntity placer, net.minecraft.world.item.ItemStack stack) {
        if (!level.isClientSide && level.getBlockEntity(pos) instanceof OfficeDevice pc) {
            pc.unpack(stack);
            pc.setChanged();
        }
    }

    @Override protected java.util.List<net.minecraft.world.item.ItemStack> getDrops(BlockState state,
            net.minecraft.world.level.storage.loot.LootParams.Builder params) {
        var drops = super.getDrops(state, params);
        if (params.getOptionalParameter(net.minecraft.world.level.storage.loot.parameters.LootContextParams.BLOCK_ENTITY)
                instanceof OfficeDevice pc)
            for (var item : drops) if (item.is(ITEM.get())) pc.pack(item);
        return drops;
    }

    @Override protected net.minecraft.world.ItemInteractionResult useItemOn(net.minecraft.world.item.ItemStack stack,
            BlockState state, Level level, BlockPos pos, Player player, net.minecraft.world.InteractionHand hand, BlockHitResult hit) {
        if (SoftwareReg.isFloppy(stack.getItem())) {
            return net.minecraft.world.ItemInteractionResult.SKIP_DEFAULT_BLOCK_INTERACTION;
        }
        if (cn.kycraft.kuayue.storage.UsbDrives.isUsb(stack)) {
            if (player instanceof net.minecraft.server.level.ServerPlayer server
                    && level.getBlockEntity(pos) instanceof OfficeDevice pc && pc.computer()) {
                pc.insertUsb(server, stack);
            }
            return net.minecraft.world.ItemInteractionResult.sidedSuccess(level.isClientSide);
        }
        return net.minecraft.world.ItemInteractionResult.PASS_TO_DEFAULT_BLOCK_INTERACTION;
    }

    @Override protected void onRemove(BlockState state, Level level, BlockPos pos, BlockState next, boolean moving) {
        if (!next.is(this) && level.getBlockEntity(pos) instanceof OfficeDevice pc && !level.isClientSide) {
            net.minecraft.world.Containers.dropContents(level, pos, pc.slots);
            pc.unlinkAll();
        }
        super.onRemove(state, level, pos, next, moving);
    }

    @Override protected InteractionResult useWithoutItem(BlockState state, Level level, BlockPos pos,
                                                        Player player, BlockHitResult hit) {
        if (player instanceof net.minecraft.server.level.ServerPlayer server
                && level.getBlockEntity(pos) instanceof OfficeDevice pc) ComputerNetwork.show(server, pc, "open", "");
        return InteractionResult.sidedSuccess(level.isClientSide);
    }
}
