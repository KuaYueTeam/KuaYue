package cn.kycraft.kuayue.parts.locomotives.dfh;

import cn.kycraft.kuayue.parts.core.multiblock.MultiCellFootprint;
import cn.kycraft.kuayue.parts.core.panel.door.OpenableTrainDoor;
import cn.kycraft.kuayue.parts.core.panel.door.TrainDoorBlock;
import cn.kycraft.kuayue.parts.core.panel.proxy.TrainPanelProxyBlock;
import cn.kycraft.kuayue.parts.core.panel.proxy.TrainPanelProxyBlockEntity;
import cn.kycraft.lattice.rendering.models.mc.proxies.ProxyModelInput;
import cn.kycraft.lattice.rendering.models.uml.dynamic.proxy.ProxyComposition;
import net.minecraft.core.BlockPos;
import net.minecraft.world.InteractionHand;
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
import org.jetbrains.annotations.Nullable;

/**
 * DFH2 roof radiator louver block: right-click toggles {@code OPEN}, driving continuous
 * loop playback of both the radiator fan ("animation") and louver blades ("animation2").
 */
public final class DFH2RoofRadiatorLouverBlock extends TrainPanelProxyBlock implements OpenableTrainDoor {
    public static final BooleanProperty OPEN = BlockStateProperties.OPEN;

    private final String fanClip;
    private final String louverClip;
    private final String idPrefix;

    public DFH2RoofRadiatorLouverBlock(Properties properties, MultiCellFootprint footprint) {
        this(properties, footprint, "animation", "animation2", "kuayue:dfh2_louver");
    }

    public DFH2RoofRadiatorLouverBlock(
            Properties properties,
            MultiCellFootprint footprint,
            String fanClip,
            String louverClip,
            String idPrefix
    ) {
        super(properties, footprint);
        this.fanClip = fanClip;
        this.louverClip = louverClip;
        this.idPrefix = idPrefix;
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
        return DFH2RoofRadiatorLouverProxy.create(element, OPEN, fanClip, louverClip, idPrefix);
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
}
