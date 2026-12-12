package cn.kycraft.kuayue.content.booking;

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

final class TicketOfficeComputer extends HorizontalDirectionalBlock {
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

    private static final String ID = "ticket_office_computer";
    private static final DeferredRegister.Blocks BLOCKS = DeferredRegister.createBlocks("kuayue");
    private static final DeferredRegister.Items ITEMS = DeferredRegister.createItems("kuayue");
    static final DeferredBlock<TicketOfficeComputer> BLOCK =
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
        return defaultBlockState().setValue(FACING, context.getHorizontalDirection().getOpposite());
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

    @Override protected InteractionResult useWithoutItem(BlockState state, Level level, BlockPos pos,
                                                        Player player, BlockHitResult hit) {
        if (level.isClientSide) TicketOfficeComputerPanel.open(pos, state.getValue(FACING));
        return InteractionResult.sidedSuccess(level.isClientSide);
    }
}
