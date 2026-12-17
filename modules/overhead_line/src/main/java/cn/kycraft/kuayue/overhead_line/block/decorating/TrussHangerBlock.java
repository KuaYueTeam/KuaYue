package cn.kycraft.kuayue.overhead_line.block.decorating;

import cn.kycraft.kuayue.overhead_line.block.support.OverheadModelBlockEntity;
import cn.kycraft.kuayue.overhead_line.block.support.OverheadModelPose;
import com.google.gson.JsonObject;
import com.simibubi.create.content.equipment.wrench.IWrenchable;
import cn.kycraft.lattice.registration.minecraft.block.BlockReg;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.StringRepresentable;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.item.context.UseOnContext;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.EntityBlock;
import net.minecraft.world.level.block.RenderShape;
import net.minecraft.world.level.block.Mirror;
import net.minecraft.world.level.block.Rotation;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.block.state.properties.DirectionProperty;
import net.minecraft.world.level.block.state.properties.EnumProperty;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.Shapes;
import net.minecraft.world.phys.shapes.VoxelShape;
import org.jetbrains.annotations.Nullable;
import org.joml.Matrix4f;

import java.util.Map;
import java.util.Objects;

/**
 * 旧版 {@code LinkedTrussBlock} 的 Next 版本：单/双硬横跨倒立柱共用这一实现。
 *
 * <p>正上方桁架优先，其次正下方；命中的桁架提供 connected_type，并把它逆时针旋转 90° 后的朝向
 * 继承给倒立柱。没有特殊桁架时，可以继承相邻倒立柱的朝向（上方优先）。</p>
 */
public final class TrussHangerBlock extends Block implements EntityBlock, OverheadStateModel, IWrenchable {
    public static final DirectionProperty FACING = BlockStateProperties.HORIZONTAL_FACING;
    public static final EnumProperty<ConnectedType> CONNECTED_TYPE =
            EnumProperty.create("connected_type", ConnectedType.class);
    public static final EnumProperty<ConnectionDirection> CONNECTION_DIRECTION =
            EnumProperty.create("connection_direction", ConnectionDirection.class);
    /** 旧版 SpecialBlockConfig 的完整识别表；不要加入 *_ad 变体或其他连接架。 */
    static final Map<ResourceLocation, ConnectedType> TRUSS_TYPES = Map.of(
            id("overhead_truss_single_a"), ConnectedType.SINGLE,
            id("overhead_truss_single_b"), ConnectedType.SINGLE,
            id("overhead_truss_single_c"), ConnectedType.SINGLE,
            id("overhead_truss_double"), ConnectedType.DOUBLE,
            id("overhead_truss_concrete"), ConnectedType.CONCRETE,
            id("overhead_triangle_truss_steel"), ConnectedType.TRIANGLE);
    private static final VoxelShape SHAPE = Shapes.box(0.1875, 0.0, 0.1875, 0.8125, 1.0, 0.8125);

    private final ResourceLocation model;
    private final ResourceLocation modelDouble;
    private final ResourceLocation modelConcrete;
    private final ResourceLocation modelTriangle;

    public TrussHangerBlock(Properties properties, ResourceLocation model, ResourceLocation modelDouble,
                            ResourceLocation modelConcrete, ResourceLocation modelTriangle) {
        super(properties.noOcclusion());
        this.model = Objects.requireNonNull(model, "model");
        this.modelDouble = Objects.requireNonNull(modelDouble, "modelDouble");
        this.modelConcrete = Objects.requireNonNull(modelConcrete, "modelConcrete");
        this.modelTriangle = Objects.requireNonNull(modelTriangle, "modelTriangle");
        registerDefaultState(getStateDefinition().any()
                .setValue(FACING, Direction.EAST)
                .setValue(CONNECTED_TYPE, ConnectedType.NONE)
                .setValue(CONNECTION_DIRECTION, ConnectionDirection.NONE));
    }

    @Override
    protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) {
        builder.add(FACING, CONNECTED_TYPE, CONNECTION_DIRECTION);
    }

    @Nullable
    @Override
    public BlockState getStateForPlacement(BlockPlaceContext context) {
        BlockState placed = defaultBlockState()
                .setValue(FACING, context.getHorizontalDirection().getOpposite());
        return withConnection(placed, context.getLevel(), context.getClickedPos());
    }

    @Override
    public BlockState rotate(BlockState state, Rotation rotation) {
        return state.setValue(FACING, rotation.rotate(state.getValue(FACING)));
    }

    @Override
    public BlockState mirror(BlockState state, Mirror mirror) {
        return rotate(state, mirror.getRotation(state.getValue(FACING)));
    }

    @Override
    public BlockState getRotatedBlockState(BlockState state, Direction targetedFace) {
        // A vertical hanger always turns about Y, including when its side is clicked.
        return rotate(state, Rotation.CLOCKWISE_90);
    }

    @Override
    public InteractionResult onSneakWrenched(BlockState state, UseOnContext context) {
        // Do not opt decorative hangers into Create's default wrench dismantling.
        return InteractionResult.PASS;
    }

    @Override
    public void onPlace(BlockState state, Level level, BlockPos pos, BlockState oldState, boolean movedByPiston) {
        super.onPlace(state, level, pos, oldState, movedByPiston);
        if (!level.isClientSide && !movedByPiston) {
            updateVerticalNeighbors(level, pos);
        }
    }

    @Override
    public void onRemove(BlockState state, Level level, BlockPos pos, BlockState newState, boolean movedByPiston) {
        super.onRemove(state, level, pos, newState, movedByPiston);
        if (!level.isClientSide && !movedByPiston) {
            updateVerticalNeighbors(level, pos);
        }
    }

    @Override
    public void neighborChanged(BlockState state, Level level, BlockPos pos, Block neighborBlock, BlockPos neighborPos,
                                boolean movedByPiston) {
        super.neighborChanged(state, level, pos, neighborBlock, neighborPos, movedByPiston);
        if (!level.isClientSide && !movedByPiston
                && (neighborPos.equals(pos.above()) || neighborPos.equals(pos.below()))) {
            BlockState updated = withConnection(state, level, pos);
            if (!updated.equals(state)) {
                level.setBlock(pos, updated, Block.UPDATE_CLIENTS | Block.UPDATE_NEIGHBORS);
            }
        }
    }

    private static void updateVerticalNeighbors(Level level, BlockPos pos) {
        updateHanger(level, pos.above());
        updateHanger(level, pos.below());
    }

    private static void updateHanger(Level level, BlockPos pos) {
        BlockState state = level.getBlockState(pos);
        if (!(state.getBlock() instanceof TrussHangerBlock hanger)) return;
        BlockState updated = hanger.withConnection(state, level, pos);
        if (!updated.equals(state)) {
            level.setBlock(pos, updated, Block.UPDATE_CLIENTS | Block.UPDATE_NEIGHBORS);
        }
    }

    private BlockState withConnection(BlockState state, Level level, BlockPos pos) {
        BlockState above = level.getBlockState(pos.above());
        BlockState below = level.getBlockState(pos.below());
        Connection connection = resolveConnection(
                trussTypeOf(above), trussTypeOf(below),
                above.hasProperty(FACING) ? above.getValue(FACING) : null,
                below.hasProperty(FACING) ? below.getValue(FACING) : null,
                above.getBlock() instanceof TrussHangerBlock ? above.getValue(FACING) : null,
                below.getBlock() instanceof TrussHangerBlock ? below.getValue(FACING) : null,
                state.getValue(FACING));
        return state
                .setValue(CONNECTED_TYPE, connection.type())
                .setValue(CONNECTION_DIRECTION, connection.direction())
                .setValue(FACING, connection.facing());
    }

    /** 连接结果（纯数据，便于测试）。 */
    public record Connection(ConnectedType type, ConnectionDirection direction, Direction facing) {}

    /**
     * 旧版连接规则（纯函数）：优先正上方桁架，其次下方；命中时朝向按 rotateLeft 逆时针 90°。
     * 未命中桁架时继承相邻倒立柱朝向（上方优先），最后回退到当前朝向。
     */
    public static Connection resolveConnection(ConnectedType aboveType, ConnectedType belowType,
                                               @Nullable Direction aboveFacing, @Nullable Direction belowFacing,
                                               @Nullable Direction aboveHangerFacing,
                                               @Nullable Direction belowHangerFacing,
                                               Direction currentFacing) {
        ConnectedType type;
        ConnectionDirection direction;
        Direction anchorFacing;
        if (aboveType != ConnectedType.NONE) {
            type = aboveType;
            direction = ConnectionDirection.ABOVE;
            anchorFacing = aboveFacing;
        } else if (belowType != ConnectedType.NONE) {
            type = belowType;
            direction = ConnectionDirection.BELOW;
            anchorFacing = belowFacing;
        } else {
            type = ConnectedType.NONE;
            direction = ConnectionDirection.NONE;
            anchorFacing = null;
        }
        Direction facing = currentFacing;
        if (anchorFacing != null) {
            facing = rotateLeft(anchorFacing);
        } else if (aboveHangerFacing != null) {
            facing = aboveHangerFacing;
        } else if (belowHangerFacing != null) {
            facing = belowHangerFacing;
        }
        return new Connection(type, direction, facing);
    }

    private static ConnectedType trussTypeOf(BlockState state) {
        ResourceLocation id = BuiltInRegistries.BLOCK.getKey(state.getBlock());
        return id == null ? ConnectedType.NONE : TRUSS_TYPES.getOrDefault(id, ConnectedType.NONE);
    }

    /** 旧版规则：逆时针旋转 90°（north→west→south→east→north）。 */
    private static Direction rotateLeft(Direction direction) {
        return switch (direction) {
            case NORTH -> Direction.WEST;
            case WEST -> Direction.SOUTH;
            case SOUTH -> Direction.EAST;
            case EAST -> Direction.NORTH;
            default -> direction;
        };
    }

    @Override
    protected VoxelShape getShape(BlockState state, BlockGetter level, BlockPos pos, CollisionContext context) {
        return SHAPE;
    }

    @Override
    protected VoxelShape getCollisionShape(BlockState state, BlockGetter level, BlockPos pos,
                                           CollisionContext context) {
        return SHAPE;
    }

    @Override
    protected int getLightBlock(BlockState state, BlockGetter level, BlockPos pos) {
        return 0;
    }

    @Override
    public boolean propagatesSkylightDown(BlockState state, BlockGetter level, BlockPos pos) {
        return true;
    }

    @Override
    protected RenderShape getRenderShape(BlockState state) {
        return RenderShape.INVISIBLE;
    }

    @Nullable
    @Override
    public BlockEntity newBlockEntity(BlockPos pos, BlockState state) {
        return new OverheadModelBlockEntity(pos, state);
    }

    @Override
    public ResourceLocation modelFor(BlockState state) {
        return switch (state.getValue(CONNECTED_TYPE)) {
            case DOUBLE -> modelDouble;
            case CONCRETE -> modelConcrete;
            case TRIANGLE -> modelTriangle;
            case SINGLE, NONE -> model;
        };
    }

    @Override
    public Matrix4f modelTransform(BlockState state, OverheadModelPose.Adjustment adjustment) {
        // blockstate 角度：north=0、east=90、south=180、west=270；below 时额外绕 X 轴翻转 180°。
        int yaw = Math.floorMod((int) state.getValue(FACING).toYRot() + 180, 360);
        boolean flip = state.getValue(CONNECTION_DIRECTION) == ConnectionDirection.BELOW;
        return OverheadStateModel.blockTransform(yaw, flip, adjustment);
    }

    public static BlockReg<TrussHangerBlock> createRegistration(String id, @Nullable JsonObject params) {
        ResourceLocation model = readModel(id, params, "model", null);
        if (model == null) {
            throw new IllegalArgumentException(id + ": model is required");
        }
        ResourceLocation modelDouble = readModel(id, params, "model_double", model);
        ResourceLocation modelConcrete = readModel(id, params, "model_concrete", model);
        ResourceLocation modelTriangle = readModel(id, params, "model_triangle", model);
        BlockReg<TrussHangerBlock> registration = BlockReg.of(id,
                properties -> new TrussHangerBlock(properties, model, modelDouble, modelConcrete, modelTriangle));
        registration.withBlockItem(id, () -> BlockItem::new);
        return registration;
    }

    @Nullable
    private static ResourceLocation readModel(String id, @Nullable JsonObject params, String key,
                                              @Nullable ResourceLocation fallback) {
        if (params == null || !params.has(key) || params.get(key).isJsonNull()) return fallback;
        return ResourceLocation.parse(params.get(key).getAsString());
    }

    private static ResourceLocation id(String path) {
        return ResourceLocation.fromNamespaceAndPath("kuayue", path);
    }

    public enum ConnectedType implements StringRepresentable {
        NONE("none"),
        SINGLE("single"),
        DOUBLE("double"),
        CONCRETE("concrete"),
        TRIANGLE("triangle");

        private final String name;

        ConnectedType(String name) {
            this.name = name;
        }

        @Override
        public String getSerializedName() {
            return name;
        }
    }

    public enum ConnectionDirection implements StringRepresentable {
        NONE("none"),
        ABOVE("above"),
        BELOW("below");

        private final String name;

        ConnectionDirection(String name) {
            this.name = name;
        }

        @Override
        public String getSerializedName() {
            return name;
        }
    }
}
