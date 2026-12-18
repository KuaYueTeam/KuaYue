package cn.kycraft.kuayue.overhead_line.block.support.variants;

import cn.kycraft.kuayue.overhead_line.block.support.OverheadLineAnchorTransform;
import cn.kycraft.kuayue.overhead_line.block.support.OverheadModelBlockEntity;
import cn.kycraft.kuayue.overhead_line.block.support.OverheadModelBoneOrigins;
import cn.kycraft.kuayue.overhead_line.block.support.OverheadModelPose;
import cn.kycraft.kuayue.overhead_line.block.support.HangerAdjustment;
import cn.kycraft.kuayue.overhead_line.block.support.HangerRig;
import cn.kycraft.kuayue.overhead_line.network.HangerEditService;
import cn.kycraft.kuayue.overhead_line.network.OverheadSupportEditService;
import cn.kycraft.kuayue.overhead_line.block.support.OverheadSupportType;
import cn.kycraft.kuayue.overhead_line.block.support.OverheadSupportAdjustment;
import cn.kycraft.kuayue.overhead_line.block.support.OverheadSupportPose;
import net.minecraft.world.item.context.UseOnContext;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.server.level.ServerPlayer;
import cn.kycraft.kuayue.overhead_line.wire.OverheadLineWireKind;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.EntityBlock;
import net.minecraft.world.level.block.Mirror;
import net.minecraft.world.level.block.RenderShape;
import net.minecraft.world.level.block.Rotation;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.level.block.state.properties.BooleanProperty;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.BooleanOp;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.Shapes;
import net.minecraft.world.phys.shapes.VoxelShape;
import org.jetbrains.annotations.Nullable;

import java.util.List;
import java.util.Optional;

public final class ModelledOverheadSupportBlock extends NormalOverheadSupportBlock implements EntityBlock {
    public static final BooleanProperty DIAGONAL = BooleanProperty.create("diagonal");

    private final ResourceLocation model;
    private final ResourceLocation itemModel;
    private final int modelYaw;
    private final int modelYawStep;
    private final boolean eightDirections;
    private final Vec3 modelOffset;
    private final int electronicWireSlots;
    private final @Nullable VoxelShape[] modelShapes;
    private final VoxelShape[] diagonalShapes = new VoxelShape[4];

    public ModelledOverheadSupportBlock(
            Properties properties, TrussShape shape,
            ResourceLocation model, int modelYaw, int modelYawStep) {
        this(properties, shape, model, modelYaw, modelYawStep, List.of());
    }

    public ModelledOverheadSupportBlock(Properties properties, TrussShape shape,
                                        ResourceLocation model, int modelYaw, int modelYawStep , List<Vec3> connectionsPoints) {
        this(properties, shape, model, modelYaw, modelYawStep, connectionsPoints, Integer.MAX_VALUE);
    }

    public ModelledOverheadSupportBlock(Properties properties, TrussShape shape,
                                        ResourceLocation model, int modelYaw, int modelYawStep,
                                        List<Vec3> connectionsPoints, int connectionMax) {
        this(properties, shape, model, modelYaw, modelYawStep, Vec3.ZERO, connectionsPoints, connectionMax);
    }

    public ModelledOverheadSupportBlock(Properties properties, TrussShape shape,
                                        ResourceLocation model, int modelYaw, int modelYawStep, Vec3 modelOffset,
                                        List<Vec3> connectionsPoints, int connectionMax) {
        this(properties, shape, model, model, modelYaw, modelYawStep, modelOffset, connectionsPoints, connectionMax);
    }

    public ModelledOverheadSupportBlock(Properties properties, TrussShape shape,
                                        ResourceLocation model, ResourceLocation itemModel, int modelYaw,
                                        int modelYawStep, Vec3 modelOffset, List<Vec3> connectionsPoints, int connectionMax) {
        this(properties, shape, model, itemModel, modelYaw, modelYawStep, modelOffset, connectionsPoints,
                connectionMax, false);
    }

    public ModelledOverheadSupportBlock(Properties properties, TrussShape shape,
                                        ResourceLocation model, ResourceLocation itemModel, int modelYaw,
                                        int modelYawStep, Vec3 modelOffset, List<Vec3> connectionsPoints,
                                        int connectionMax, boolean wrenchRemovalEnabled) {
        this(properties, shape, model, itemModel, modelYaw, modelYawStep, modelOffset, connectionsPoints,
                connectionMax, wrenchRemovalEnabled, 1);
    }

    public ModelledOverheadSupportBlock(Properties properties, TrussShape shape,
                                        ResourceLocation model, ResourceLocation itemModel, int modelYaw,
                                        int modelYawStep, Vec3 modelOffset, List<Vec3> connectionsPoints,
                                        int connectionMax, boolean wrenchRemovalEnabled, int electronicWireSlots) {
        this(properties, shape, model, itemModel, modelYaw, modelYawStep, modelOffset, connectionsPoints,
                connectionMax, wrenchRemovalEnabled, electronicWireSlots, List.of());
    }

    public ModelledOverheadSupportBlock(Properties properties, TrussShape shape,
                                        ResourceLocation model, ResourceLocation itemModel, int modelYaw,
                                        int modelYawStep, Vec3 modelOffset, List<Vec3> connectionsPoints,
                                        int connectionMax, boolean wrenchRemovalEnabled, int electronicWireSlots,
                                        List<AABB> modelBoxes) {
        super(properties, shape, connectionsPoints, connectionMax, wrenchRemovalEnabled);
        this.model = model;
        this.itemModel = itemModel;
        this.modelYaw = modelYaw;
        this.modelYawStep = modelYawStep;
        this.eightDirections = OverheadSupportRotation.usesEightDirections(modelYawStep);
        this.modelOffset = modelOffset;
        if (electronicWireSlots < 1 || electronicWireSlots > 2) {
            throw new IllegalArgumentException("electronic_wire_slots must be 1 or 2");
        }
        this.electronicWireSlots = electronicWireSlots;
        if (modelBoxes.isEmpty()) {
            modelShapes = null;
        } else {
            modelShapes = new VoxelShape[8];
            for (int index = 0; index < modelShapes.length; index++) {
                int yaw = OverheadSupportRotation.modelYaw(modelYaw, modelYawStep, index);
                var pose = new OverheadModelPose(yaw, modelOffset, OverheadModelPose.Adjustment.IDENTITY);
                VoxelShape modelShape = Shapes.empty();
                for (AABB box : modelBoxes) {
                    modelShape = Shapes.joinUnoptimized(modelShape, Shapes.create(pose.transformBounds(box)), BooleanOp.OR);
                }
                modelShapes[index] = modelBoxes.size() == 1 ? modelShape : modelShape.optimize();
            }
        }
        // Old saved states have no diagonal property and must retain their cardinal orientation.
        registerDefaultState(defaultBlockState().setValue(DIAGONAL, false));
        if (eightDirections && shape != TrussShape.FULL_BLOCK) {
            for (int i = 0; i < diagonalShapes.length; i++) {
                diagonalShapes[i] = OverheadSupportRotation.rotateShape(
                        shapeOf(shape, OverheadSupportRotation.facing(i * 2)), modelYawStep);
            }
        }
    }

    public ResourceLocation model() {
        return model;
    }

    public ResourceLocation itemModel() {
        return itemModel;
    }

    public Vec3 modelOffset() {
        return modelOffset;
    }

    /** Declared slot policy; missing anchor resources must never disable per-slot capacity checks. */
    public int electronicWireSlots() {
        return electronicWireSlots;
    }

    public int modelYaw(BlockState state) {
        return OverheadSupportRotation.modelYaw(modelYaw, modelYawStep, rotationIndex(state));
    }

    public OverheadModelPose modelPose(BlockState state, OverheadModelPose.Adjustment adjustment) {
        return new OverheadModelPose(modelYaw(state), modelOffset, adjustment);
    }

    /** Resolves an exact native bone name using the registered pose and block state. */
    public Optional<Vec3> resolveBoneAnchor(BlockPos pos, BlockState state, String boneName) {
        if (OverheadSupportType.find(state) != null)
            return resolveEditedAnchor(pos, state, boneName, OverheadSupportAdjustment.ZERO);
        return resolveBoneAnchor(pos, state, boneName, OverheadModelPose.Adjustment.IDENTITY);
    }

    /** Uses the same root and editable bone deformation as the world model and the GUI. */
    public Optional<Vec3> resolveBoneAnchor(BlockGetter level, BlockPos pos, BlockState state, String boneName) {
        if (level != null && level.getBlockEntity(pos) instanceof OverheadModelBlockEntity entity
                && !entity.isRemoved() && entity.getBlockState().is(this)) {
            if (OverheadSupportType.find(state) != null)
                return resolveEditedAnchor(pos, state, boneName, entity.supportAdjustment());
            return resolveEditedAnchor(pos, state, boneName, entity.modelAdjustment(), entity.hangerAdjustment());
        }
        return resolveBoneAnchor(pos, state, boneName);
    }

    public Optional<Vec3> resolveEditedAnchor(BlockPos pos, BlockState state, String bone,
                                               OverheadSupportAdjustment adjustment) {
        var type = OverheadSupportType.find(state);
        return type == null ? Optional.empty() : OverheadSupportPose.anchor(type, adjustment, pos, modelYaw(state), bone);
    }

    @Override
    public InteractionResult onWrenched(BlockState state, UseOnContext context) {
        if (OverheadSupportType.find(state) == null || context.getPlayer() == null
                || context.getPlayer().isShiftKeyDown()) return super.onWrenched(state, context);
        if (context.getPlayer() instanceof ServerPlayer player) OverheadSupportEditService.open(player, context.getClickedPos());
        return InteractionResult.sidedSuccess(context.getLevel().isClientSide());
    }

    public Optional<Vec3> resolveEditedAnchor(BlockPos pos, BlockState state, String boneName,
                                             OverheadModelPose.Adjustment root, HangerAdjustment edit) {
        if (OverheadSupportType.find(state) != null)
            return resolveEditedAnchor(pos, state, boneName, OverheadSupportAdjustment.ZERO);
        var effective = new OverheadModelPose.Adjustment(root.translation().add(0, edit.lift(), 0),
                root.yawDegrees(), root.scale());
        HangerRig rig = HangerRig.forModel(model);
        return OverheadModelBoneOrigins.origin(model, boneName)
                .map(point -> rig == null ? point : rig.anchor(boneName, point, edit))
                .map(point -> modelPose(state, effective).toWorld(pos, point));
    }

    @Override
    protected InteractionResult useWithoutItem(BlockState state, Level level, BlockPos pos,
                                                Player player, BlockHitResult hit) {
        if (OverheadSupportType.find(state) != null || !player.getMainHandItem().isEmpty()
                || cn.kycraft.kuayue.overhead_line.block.support.HangerCatalog.find(state) == null) {
            return InteractionResult.PASS;
        }
        if (player instanceof ServerPlayer serverPlayer) HangerEditService.open(serverPlayer, pos);
        return InteractionResult.sidedSuccess(level.isClientSide());
    }

    private Optional<Vec3> resolveBoneAnchor(BlockPos pos, BlockState state, String boneName,
                                             OverheadModelPose.Adjustment adjustment) {
        return OverheadModelBoneOrigins.origin(model, boneName)
                .map(point -> modelPose(state, adjustment).toWorld(pos, point));
    }

    private int rotationIndex(BlockState state) {
        return OverheadSupportRotation.index(state.getValue(FACING), isDiagonal(state));
    }

    private boolean isDiagonal(BlockState state) {
        return eightDirections && state.getValue(DIAGONAL);
    }

    private BlockState withRotation(BlockState state, int index) {
        return state.setValue(FACING, OverheadSupportRotation.facing(index))
                .setValue(DIAGONAL, eightDirections && OverheadSupportRotation.diagonal(index));
    }

    @Override
    public BlockState getStateForPlacement(BlockPlaceContext context) {
        if (!eightDirections) return super.getStateForPlacement(context).setValue(DIAGONAL, false);
        return withRotation(defaultBlockState(), OverheadSupportRotation.placementIndex(
                context.getRotation(), getTrussShape() == TrussShape.FULL_BLOCK));
    }

    @Override
    protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) {
        super.createBlockStateDefinition(builder);
        builder.add(DIAGONAL);
    }

    @Override
    protected BlockState rotate(BlockState state, Rotation rotation) {
        if (!eightDirections) return super.rotate(state, rotation).setValue(DIAGONAL, false);
        return withRotation(state, rotation.rotate(rotationIndex(state), 8));
    }

    @Override
    protected BlockState mirror(BlockState state, Mirror mirror) {
        if (!eightDirections) return super.mirror(state, mirror).setValue(DIAGONAL, false);
        return withRotation(state, OverheadSupportRotation.mirror(rotationIndex(state), mirror));
    }

    @Override
    public Optional<Vec3> resolveAnchor(BlockPos pos, BlockState state, int pointIndex,
                                       OverheadLineWireKind kind) {
        Optional<Vec3> anchor = super.resolveAnchor(pos, state, pointIndex, kind);
        if (!isDiagonal(state)) return anchor;
        Vec3 pivot = Vec3.atLowerCornerOf(pos).add(OverheadLineAnchorTransform.PIVOT);
        return anchor.map(point -> OverheadSupportRotation.rotatePoint(point, pivot, modelYawStep));
    }

    @Override
    protected VoxelShape getShape(BlockState state, BlockGetter level, BlockPos pos, CollisionContext context) {
        var type = OverheadSupportType.find(state);
        if (type != null) {
            var edit = level != null && level.getBlockEntity(pos) instanceof OverheadModelBlockEntity entity
                    ? entity.supportAdjustment() : OverheadSupportAdjustment.ZERO;
            return Shapes.create(OverheadSupportPose.bounds(type, modelYaw(state), edit));
        }
        if (modelShapes != null) return modelShapes[rotationIndex(state)];
        // Full-block supports retain their unit-cube interaction shape.
        if (isDiagonal(state) && getTrussShape() != TrussShape.FULL_BLOCK) {
            return diagonalShapes[rotationIndex(state) / 2];
        }
        return super.getShape(state, level, pos, context);
    }

    @Override
    protected VoxelShape getCollisionShape(BlockState state, BlockGetter level, BlockPos pos, CollisionContext context) {
        if (modelShapes != null) return modelShapes[rotationIndex(state)];
        if (isDiagonal(state) && getTrussShape() != TrussShape.FULL_BLOCK) {
            return diagonalShapes[rotationIndex(state) / 2];
        }
        return super.getCollisionShape(state, level, pos, context);
    }

    @Override
    public OverheadModelBlockEntity newBlockEntity(BlockPos pos, BlockState state) {
        return new OverheadModelBlockEntity(pos, state);
    }

    @Override
    protected RenderShape getRenderShape(BlockState state) {
        return usesNeoForgeObj() ? RenderShape.MODEL : RenderShape.INVISIBLE;
    }

    // Temporary comparison with the registered KasugaLibNext models.
    private static final boolean USE_NATIVE_TRUSS_OBJ = true;

    private boolean usesNeoForgeObj() {
        return USE_NATIVE_TRUSS_OBJ && "kuayue".equals(model.getNamespace())
                && switch (model.getPath()) {
                    case "models/block/overhead_line/overhead_pillar_concrete_truss_a.obj",
                         "models/block/overhead_line/overhead_pillar_concrete_truss_b.obj" -> true;
                    default -> false;
                };
    }
}
