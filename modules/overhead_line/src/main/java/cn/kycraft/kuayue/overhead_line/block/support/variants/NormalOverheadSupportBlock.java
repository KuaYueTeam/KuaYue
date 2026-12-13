package cn.kycraft.kuayue.overhead_line.block.support.variants;

import cn.kycraft.kuayue.overhead_line.block.support.OverheadLineAnchorTransform;
import cn.kycraft.kuayue.overhead_line.save.OverheadLineSavedData;
import cn.kycraft.kuayue.overhead_line.wire.OverheadLineSync;
import cn.kycraft.kuayue.overhead_line.wire.OverheadLineWireKind;
import com.simibubi.create.content.equipment.wrench.IWrenchable;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.chat.Component;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.item.context.UseOnContext;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Mirror;
import net.minecraft.world.level.block.Rotation;
import net.minecraft.world.level.block.state.BlockBehaviour;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.block.state.properties.DirectionProperty;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.Shapes;
import net.minecraft.world.phys.shapes.VoxelShape;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.level.BlockEvent;
import java.util.Objects;

import java.util.List;
import java.util.Optional;

public class NormalOverheadSupportBlock extends Block implements IWrenchable {
    public static final DirectionProperty FACING = BlockStateProperties.HORIZONTAL_FACING;
    private static final String CONNECTIONS_UNREADABLE_KEY = "kuayue.overhead_line.wrench.connections_unreadable";

    /** Server-side outcome of one sneak-wrench request, computed once before any mutation. */
    public enum WrenchDecision {
        UNREADABLE, REMOVE_WIRES, REMOVE_SUPPORT
    }

    public enum TrussShape {
        FULL_BLOCK, SMALL, BIG, PILLAR
    }

    private static final VoxelShape SMALL_TRUSS_NS = Shapes.box(0.4375, 0.0, 0.0, 0.5625, 1.0, 1.0);
    private static final VoxelShape SMALL_TRUSS_WE = Shapes.box(0.0, 0.0, 0.4375, 1.0, 1.0, 0.5625);
    private static final VoxelShape BIG_TRUSS_NS = Shapes.box(0.25, 0.0, 0.0, 0.75, 1.0, 1.0);
    private static final VoxelShape BIG_TRUSS_WE = Shapes.box(0.0, 0.0, 0.25, 1.0, 1.0, 0.75);
    private static final VoxelShape PILLAR_TRUSS_NS = Shapes.box(0.25, 0.25, 0.0, 0.75, 0.75, 1.0);
    private static final VoxelShape PILLAR_TRUSS_WE = Shapes.box(0.0, 0.25, 0.25, 1.0, 0.75, 0.75);

    private final TrussShape trussShape;
    private final List<Vec3> connectionPoints;
    private final int connectionMax;
    private final boolean wrenchRemovalEnabled;

    public NormalOverheadSupportBlock(BlockBehaviour.Properties properties, List<Vec3> connectionPoints) {
        this(properties, TrussShape.FULL_BLOCK, connectionPoints, Integer.MAX_VALUE, false);
    }

    public NormalOverheadSupportBlock(BlockBehaviour.Properties properties, List<Vec3> connectionPoints,
                                      boolean wrenchRemovalEnabled) {
        this(properties, TrussShape.FULL_BLOCK, connectionPoints, Integer.MAX_VALUE, wrenchRemovalEnabled);
    }

    public NormalOverheadSupportBlock(BlockBehaviour.Properties properties, TrussShape trussShape, List<Vec3> connectionPoints) {
        this(properties, trussShape, connectionPoints, Integer.MAX_VALUE, false);
    }

    public NormalOverheadSupportBlock(BlockBehaviour.Properties properties, TrussShape trussShape,
                                      List<Vec3> connectionPoints, int connectionMax) {
        this(properties, trussShape, connectionPoints, connectionMax, false);
    }

    public NormalOverheadSupportBlock(BlockBehaviour.Properties properties, TrussShape trussShape,
                                      List<Vec3> connectionPoints, int connectionMax, boolean wrenchRemovalEnabled) {
        super(properties);
        this.trussShape = Objects.requireNonNull(trussShape, "trussShape");
        this.connectionPoints = List.copyOf(connectionPoints);
        this.connectionMax = connectionMax;
        this.wrenchRemovalEnabled = wrenchRemovalEnabled;
        registerDefaultState(getStateDefinition().any().setValue(FACING, Direction.EAST));
    }

    /** Whether sneak-wrenching this block type may strip wires and then remove the support. */
    public boolean isWrenchRemovalEnabled() {
        return wrenchRemovalEnabled;
    }

    public int getConnectionMax() {
        return connectionMax;
    }

    protected TrussShape getTrussShape() {
        return trussShape;
    }

    @Override
    public BlockState getStateForPlacement(BlockPlaceContext context) {
        Direction direction = context.getHorizontalDirection();
        return defaultBlockState().setValue(FACING, trussShape == TrussShape.FULL_BLOCK ? direction : direction.getOpposite());
    }

    @Override
    protected void onRemove(BlockState state, Level level, BlockPos pos, BlockState replacement, boolean movedByPiston) {
        super.onRemove(state, level, pos, replacement, movedByPiston);
        if (!replacement.is(this) && level instanceof ServerLevel serverLevel
                && !cn.kycraft.kuayue.overhead_line.network.HangerEditService.preservingConnections(level, pos)) {
            OverheadLineSync.removeAt(serverLevel, pos);
        }
    }

    /**
     * Supports only opt into sneak-wrench removal through their registration; never rotate.
     * Returning PASS keeps this entry point from claiming any wrench usage.
     */
    @Override
    public InteractionResult onWrenched(BlockState state, UseOnContext context) {
        return InteractionResult.PASS;
    }

    /**
     * Sneak-wrench removes only the oldest connection attached to this support, returns the wire
     * item that installed it, and stops there. The support is kept even when its last wire is taken;
     * only a later request, evaluated against the same server-side saved data, may fall through to
     * the default support removal.
     */
    @Override
    public InteractionResult onSneakWrenched(BlockState state, UseOnContext context) {
        if (!wrenchRemovalEnabled) return InteractionResult.PASS;

        Level level = context.getLevel();
        if (!(level instanceof ServerLevel serverLevel)) return InteractionResult.SUCCESS;

        Player player = context.getPlayer();
        if (player == null || !player.mayBuild()) return InteractionResult.PASS;

        BlockPos pos = context.getClickedPos();
        OverheadLineSavedData connections = OverheadLineSavedData.STORAGE.get(serverLevel.dimension());
        WrenchDecision decision = decideWrenchRequest(connections, pos);
        if (decision == WrenchDecision.UNREADABLE) {
            player.displayClientMessage(Component.translatable(CONNECTIONS_UNREADABLE_KEY), true);
            return InteractionResult.SUCCESS;
        }
        if (decision == WrenchDecision.REMOVE_WIRES) {
            // Mirror Create's own removal: publish a cancellable break event before mutating.
            BlockEvent.BreakEvent event = new BlockEvent.BreakEvent(level, pos, level.getBlockState(pos), player);
            NeoForge.EVENT_BUS.post(event);
            if (event.isCanceled()) return InteractionResult.SUCCESS;

            // Exactly one span is taken per request. An empty result means the data changed
            // concurrently, so never fall through to support removal here.
            var removed = OverheadLineSync.removeOldestAt(serverLevel, pos);
            if (removed.isEmpty()) return InteractionResult.SUCCESS;
            var refund = removed.get().refundStack();
            if (shouldDropRefund(player.hasInfiniteMaterials(), refund)) {
                // Respects the doTileDrops game rule on its own.
                Block.popResource(serverLevel, pos, refund);
            }
            IWrenchable.playRemoveSound(level, pos);
            return InteractionResult.SUCCESS;
        }
        // The default implementation publishes its own break event; do not duplicate it here.
        return IWrenchable.super.onSneakWrenched(state, context);
    }

    /**
     * Decides the request strictly from the server-side connection data. The connection state is
     * sampled once, before any mutation, so a wire removal can never fall through to support removal.
     */
    public static WrenchDecision decideWrenchRequest(OverheadLineSavedData connections, BlockPos pos) {
        if (!connections.isReadable()) return WrenchDecision.UNREADABLE;
        return connections.hasConnectionsAt(pos) ? WrenchDecision.REMOVE_WIRES : WrenchDecision.REMOVE_SUPPORT;
    }

    /**
     * Loot is generated only for non-creative operators and only when the removed span returned an
     * item. Creative-installed spans store no refund at all, so they never drop one either.
     */
    static boolean shouldDropRefund(boolean infiniteMaterials, ItemStack refund) {
        return !infiniteMaterials && refund != null && !refund.isEmpty();
    }

    @Override
    protected BlockState rotate(BlockState state, Rotation rotation) {
        return state.setValue(FACING, rotation.rotate(state.getValue(FACING)));
    }

    @Override
    protected BlockState mirror(BlockState state, Mirror mirror) {
        return state.setValue(FACING, mirror.mirror(state.getValue(FACING)));
    }

    @Override
    protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) {
        super.createBlockStateDefinition(builder);
        builder.add(FACING);
    }

    @Override
    protected VoxelShape getShape(BlockState state, BlockGetter level, BlockPos pos, CollisionContext context) {
        return shapeOf(trussShape, state.getValue(FACING));
    }

    @Override
    protected VoxelShape getCollisionShape(BlockState state, BlockGetter level, BlockPos pos, CollisionContext context) {
        return trussShape == TrussShape.FULL_BLOCK ? super.getCollisionShape(state, level, pos, context) : shapeOf(trussShape, state.getValue(FACING));
    }

    protected static VoxelShape shapeOf(TrussShape trussShape, Direction facing) {
        boolean westEast = facing == Direction.EAST || facing == Direction.WEST;
        return switch (trussShape) {
            case FULL_BLOCK -> Shapes.block();
            case BIG -> westEast ? BIG_TRUSS_WE : BIG_TRUSS_NS;
            case PILLAR -> westEast ? PILLAR_TRUSS_WE : PILLAR_TRUSS_NS;
            case SMALL -> westEast ? SMALL_TRUSS_WE : SMALL_TRUSS_NS;
        };
    }

    public Optional<Vec3> resolveAnchor(BlockPos pos, BlockState state, int pointIndex,
                                        OverheadLineWireKind kind) {
        if (pointIndex < 0 || pointIndex >= connectionPoints.size()) return Optional.empty();
        Vec3 anchor = OverheadLineAnchorTransform.toWorld(pos, state.getValue(FACING), connectionPoints.get(pointIndex));
        return Optional.of(adjustWireAnchor(anchor, state, kind));
    }

    protected Vec3 adjustWireAnchor(Vec3 anchor, BlockState state,
                                    OverheadLineWireKind kind) {
        return anchor;
    }

    public int getConnectionPointCount(){
        return connectionPoints.size();
    }
}
