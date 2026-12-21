package cn.kycraft.kuayue.parts.locomotives.dfh;

import cn.kycraft.kuayue.parts.core.multiblock.MultiCellFootprint;
import cn.kycraft.kuayue.parts.core.panel.door.OpenableTrainDoor;
import cn.kycraft.kuayue.parts.core.panel.proxy.TrainPanelProxyBlock;
import cn.kycraft.kuayue.parts.core.panel.proxy.TrainPanelProxyBlockEntity;
import cn.kycraft.lattice.rendering.models.mc.proxies.ProxyModelInput;
import cn.kycraft.lattice.rendering.models.uml.dynamic.proxy.ProxyComposition;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.block.state.properties.BooleanProperty;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;

/**
 * DFH2 right cab door + corridor door block with independent open states and hit-location toggling.
 */
public final class DFH2CabRightDoorBlock extends TrainPanelProxyBlock implements OpenableTrainDoor {
    public static final BooleanProperty OPEN = BlockStateProperties.OPEN;
    public static final BooleanProperty CORRIDOR_OPEN = BooleanProperty.create("corridor_open");

    public DFH2CabRightDoorBlock(Properties properties, MultiCellFootprint footprint) {
        super(properties, footprint);
        registerDefaultState(defaultBlockState()
                .setValue(OPEN, false)
                .setValue(CORRIDOR_OPEN, false));
    }

    @Override
    public BooleanProperty doorOpenProperty() {
        return OPEN;
    }

    @Override
    public BooleanProperty doorOpenPropertyForHit(
            BlockState state,
            BlockPos pos,
            @Nullable Vec3 hitLocation
    ) {
        return hitLocation == null ? OPEN : selectDoorProperty(state, pos, hitLocation);
    }

    @Override
    protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) {
        super.createBlockStateDefinition(builder.add(OPEN, CORRIDOR_OPEN));
    }

    @Override
    public @Nullable BlockState getStateForPlacement(BlockPlaceContext context) {
        BlockState state = super.getStateForPlacement(context);
        return state == null ? null : state.setValue(OPEN, false).setValue(CORRIDOR_OPEN, false);
    }

    @Override
    public ProxyComposition<TrainPanelProxyBlockEntity, ProxyModelInput, Void, Void, Void>
    createProxyComposition(TrainPanelProxyBlockEntity element) {
        return DFH2CabRightDoorProxy.create(element, OPEN, CORRIDOR_OPEN);
    }

    @Override
    protected InteractionResult useWithoutItem(
            BlockState state,
            Level level,
            BlockPos pos,
            Player player,
            BlockHitResult hitResult
    ) {
        BooleanProperty target = selectDoorProperty(state, pos, hitResult.getLocation());
        boolean nextOpen = !state.getValue(target);
        if (!level.isClientSide) {
            level.setBlock(pos, state.setValue(target, nextOpen), Block.UPDATE_ALL);
            level.playSound(
                    null,
                    pos,
                    nextOpen ? SoundEvents.IRON_DOOR_OPEN : SoundEvents.IRON_DOOR_CLOSE,
                    SoundSource.BLOCKS,
                    1.0f,
                    level.getRandom().nextFloat() * 0.1f + 0.9f
            );
        }
        return InteractionResult.sidedSuccess(level.isClientSide);
    }

    private static BooleanProperty selectDoorProperty(BlockState state, BlockPos pos, Vec3 hitLocation) {
        double dx = hitLocation.x - pos.getX();
        double dz = hitLocation.z - pos.getZ();
        Direction facing = state.getValue(FACING);
        // Inverse rotate into canonical north-facing local coordinates [0..1]
        double lx;
        double lz;
        switch (facing) {
            case EAST -> {
                lx = dz;
                lz = 1.0 - dx;
            }
            case SOUTH -> {
                lx = 1.0 - dx;
                lz = 1.0 - dz;
            }
            case WEST -> {
                lx = 1.0 - dz;
                lz = dx;
            }
            default -> {
                lx = dx;
                lz = dz;
            }
        }
        // Unified (-8,0,-8) alignment:
        // Side door sits along X in [0/16..2/16], Z in [0/16..8.5/16]
        // Corridor door sits along X in [1/16..9.5/16], Z in [8/16..10.5/16]
        if (lx > (2.0 / 16.0) || lz > (8.2 / 16.0)) {
            return CORRIDOR_OPEN;
        }
        return OPEN;
    }

    private static double sq(double v) {
        return v * v;
    }
}
