package cn.kycraft.kuayue.parts.core.panel.proxy;

import cn.kycraft.kuayue.parts.core.multiblock.MultiCellFootprint;
import cn.kycraft.kuayue.parts.core.panel.door.OpenableTrainDoor;
import cn.kycraft.kuayue.parts.core.panel.door.TrainDoorBlock;
import cn.kycraft.lattice.rendering.models.mc.proxies.ProxyModelInput;
import cn.kycraft.lattice.rendering.models.uml.dynamic.proxy.ProxyComposition;
import net.minecraft.core.BlockPos;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.item.context.UseOnContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.block.state.properties.BooleanProperty;
import net.minecraft.world.level.block.state.properties.DoorHingeSide;
import net.minecraft.world.phys.BlockHitResult;
import org.jetbrains.annotations.Nullable;

/**
 * Panel that plays one artist-authored clip from the mounted model instead of swapping models.
 *
 * <p>Content supplies the clip name through {@code params.clip}; everything that makes the state
 * change feel like a door — forward playback on open, reverse on close, resuming from the frame an
 * interrupted clip reached — stays in {@link PanelBooleanClipProxy}. Selection and collision come
 * from {@code params.shape_bindings}, so the vehicle resource file owns the geometry.
 */
public class TrainPanelProxyClipBlock extends TrainPanelProxyBlock implements OpenableTrainDoor {
    public static final BooleanProperty OPEN = BlockStateProperties.OPEN;

    private final String clipName;
    private final String clipIdPrefix;

    public TrainPanelProxyClipBlock(
            Properties properties,
            MultiCellFootprint footprint,
            String clipName,
            String clipIdPrefix
    ) {
        super(properties, footprint);
        this.clipName = clipName;
        this.clipIdPrefix = clipIdPrefix;
        registerDefaultState(defaultBlockState().setValue(OPEN, false));
    }

    @Override
    public BooleanProperty doorOpenProperty() {
        return OPEN;
    }

    @Override
    protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) {
        super.createBlockStateDefinition(builder.add(OPEN));
    }

    @Override
    public @Nullable BlockState getStateForPlacement(BlockPlaceContext context) {
        BlockState state = super.getStateForPlacement(context);
        return state == null ? null : state.setValue(OPEN, false);
    }

    @Override
    public ProxyComposition<TrainPanelProxyBlockEntity, ProxyModelInput, Void, Void, Void>
    createProxyComposition(TrainPanelProxyBlockEntity element) {
        return PanelBooleanClipProxy.create(element, OPEN, clipName, clipIdPrefix);
    }

    @Override
    protected InteractionResult useWithoutItem(
            BlockState state,
            Level level,
            BlockPos pos,
            Player player,
            BlockHitResult hitResult
    ) {
        return TrainDoorBlock.doorUse(
                state,
                level,
                pos,
                player,
                InteractionHand.MAIN_HAND,
                hitResult
        );
    }

    /**
     * Clip-driven panel variant that also carries {@code hinge=left|right} so asymmetric panels can
     * select a mirrored model group without duplicating blocks.
     */
    public static final class Hinge extends TrainPanelProxyClipBlock {
        public Hinge(
                Properties properties,
                MultiCellFootprint footprint,
                String clipName,
                String clipIdPrefix
        ) {
            super(properties, footprint, clipName, clipIdPrefix);
            registerDefaultState(defaultBlockState()
                    .setValue(BlockStateProperties.DOOR_HINGE, DoorHingeSide.LEFT));
        }

        @Override
        protected void createBlockStateDefinition(
                StateDefinition.Builder<Block, BlockState> builder
        ) {
            super.createBlockStateDefinition(builder.add(BlockStateProperties.DOOR_HINGE));
        }

        @Override
        public InteractionResult onWrenched(BlockState state, UseOnContext context) {
            return cycleHingeOnWrenched(state, context);
        }
    }
}
