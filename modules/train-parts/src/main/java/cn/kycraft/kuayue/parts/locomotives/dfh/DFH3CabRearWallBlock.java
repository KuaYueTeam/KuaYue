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
 * DFH3 cab rear wall block with independent left and right engine-room doors ("左门" and "右门").
 * Right-clicking selects the left or right door based on horizontal hit position.
 */
public final class DFH3CabRearWallBlock extends TrainPanelProxyBlock implements OpenableTrainDoor {
    public static final BooleanProperty OPEN = BlockStateProperties.OPEN;
    public static final BooleanProperty RIGHT_OPEN = BooleanProperty.create("right_open");

    public DFH3CabRearWallBlock(Properties properties, MultiCellFootprint footprint) {
        super(properties, footprint);
        registerDefaultState(defaultBlockState()
                .setValue(OPEN, false)
                .setValue(RIGHT_OPEN, false));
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
        if (hitLocation == null) {
            return OPEN;
        }
        BooleanProperty target = selectDoorProperty(state, pos, hitLocation);
        return target != null ? target : OPEN;
    }

    @Override
    protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) {
        super.createBlockStateDefinition(builder.add(OPEN, RIGHT_OPEN));
    }

    @Override
    public @Nullable BlockState getStateForPlacement(BlockPlaceContext context) {
        BlockState state = super.getStateForPlacement(context);
        return state == null ? null : state.setValue(OPEN, false).setValue(RIGHT_OPEN, false);
    }

    @Override
    public ProxyComposition<TrainPanelProxyBlockEntity, ProxyModelInput, Void, Void, Void>
    createProxyComposition(TrainPanelProxyBlockEntity element) {
        return DFH3CabRearWallProxy.create(element, OPEN, RIGHT_OPEN);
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
        if (target == null) {
            return InteractionResult.PASS;
        }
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

    private static @Nullable BooleanProperty selectDoorProperty(BlockState state, BlockPos pos, Vec3 hitLocation) {
        double rx = hitLocation.x - (pos.getX() + 0.5);
        double rz = hitLocation.z - (pos.getZ() + 0.5);
        Direction facing = state.getValue(FACING);
        // Inverse rotate into canonical north-facing local X (anchor spans [0..1])
        double lx = switch (facing) {
            case EAST -> 0.5 + rz;
            case SOUTH -> 0.5 - rx;
            case WEST -> 0.5 - rz;
            default -> 0.5 + rx;
        };
        // Left door ("左门") spans X in [21/16..31/16] (upper companion cell [+1, 1, 0]).
        // Right door ("右门") spans X in [-15/16..-5/16] (upper companion cell [-1, 1, 0]).
        // Lower side cells [±1, 0, 0] are left free for the exterior cab doors (dfh3_cab_door).
        // Clicking the center partition between them does not toggle either door.
        if (lx >= (20.5 / 16.0)) {
            return OPEN;
        }
        if (lx <= (-4.5 / 16.0)) {
            return RIGHT_OPEN;
        }
        return null;
    }
}
