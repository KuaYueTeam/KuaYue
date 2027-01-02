package cn.kycraft.kuayue.overhead_line.block.decorating;

import cn.kycraft.kuayue.overhead_line.block.support.OverheadModelBlockEntity;
import cn.kycraft.kuayue.overhead_line.block.support.OverheadModelPose;
import com.google.gson.JsonObject;
import com.simibubi.create.content.equipment.wrench.IWrenchable;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.item.context.UseOnContext;
import net.minecraft.world.level.block.Rotation;
import cn.kycraft.lattice.registration.minecraft.block.BlockReg;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.tags.TagKey;
import net.minecraft.util.StringRepresentable;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.EntityBlock;
import net.minecraft.world.level.block.RenderShape;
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

import java.util.List;
import java.util.Objects;

/**
 * 旧版 {@code SimpleOverheadLinePillarBlock} 的 Next 版本：四种支柱共用这一实现。
 *
 * <p>状态：{@code facing} 水平四向 + {@code vertical_type}（top/middle/bottom/single）。纵向连接
 * 判定沿用旧版规则——同一种方块，或 {@code kuayue:overhead_line/overhead_pillar_middle} 标签成员。</p>
 */
public class OverheadPillarBlock extends Block implements EntityBlock, OverheadStateModel {
    public static final DirectionProperty FACING = BlockStateProperties.HORIZONTAL_FACING;
    public static final EnumProperty<VerticalType> VERTICAL_TYPE =
            EnumProperty.create("vertical_type", VerticalType.class);
    /** 旧版 AllTags.OVERHEAD_PILLAR_MIDDLE，标签文件为空时退化为“同一种方块”。 */
    public static final TagKey<Block> OVERHEAD_PILLAR_MIDDLE = TagKey.create(Registries.BLOCK,
            ResourceLocation.fromNamespaceAndPath("kuayue", "overhead_line/overhead_pillar_middle"));
    /** 旧版 TrainPanelShapes.getOverheadLinePillarShape 的结果（旋转 90° 不变）。 */
    private static final VoxelShape SHAPE = Shapes.box(0.1875, 0.0, 0.1875, 0.8125, 1.0, 0.8125);

    private final ResourceLocation modelMiddle;
    private final ResourceLocation modelBottom;
    private final ResourceLocation modelTop;
    /** 旧版底部模型带底座贴图；Next 的 Java 模型只有单一材质，底座拆成独立图层。 */
    @Nullable
    private final ResourceLocation modelBottomBase;
    /** 方柱按玩家朝向的反方向放置，并随 facing 旋转模型；圆柱只继承朝向。 */
    private final boolean directional;

    public OverheadPillarBlock(Properties properties, ResourceLocation modelMiddle, ResourceLocation modelBottom,
                               ResourceLocation modelTop, @Nullable ResourceLocation modelBottomBase,
                               boolean directional) {
        super(properties.noOcclusion());
        this.modelMiddle = Objects.requireNonNull(modelMiddle, "modelMiddle");
        this.modelBottom = Objects.requireNonNull(modelBottom, "modelBottom");
        this.modelTop = Objects.requireNonNull(modelTop, "modelTop");
        this.modelBottomBase = modelBottomBase;
        this.directional = directional;
        registerDefaultState(getStateDefinition().any()
                .setValue(FACING, Direction.EAST)
                .setValue(VERTICAL_TYPE, VerticalType.SINGLE));
    }

    @Override
    protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) {
        builder.add(FACING, VERTICAL_TYPE);
    }

    @Nullable
    @Override
    public BlockState getStateForPlacement(BlockPlaceContext context) {
        Level level = context.getLevel();
        BlockPos pos = context.getClickedPos();
        Direction inherited = connectedFacing(level.getBlockState(pos.below()));
        if (inherited == null && directional) {
            inherited = connectedFacing(level.getBlockState(pos.above()));
        }
        Direction facing = facingForPlacement(inherited, directional, context.getHorizontalDirection());
        return defaultBlockState()
                .setValue(FACING, facing)
                .setValue(VERTICAL_TYPE, verticalTypeAt(level, pos));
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
        // 只关心正上/正下方变化：支柱或支撑方块的替换会改变分段状态。
        if (!level.isClientSide && !movedByPiston
                && (neighborPos.equals(pos.above()) || neighborPos.equals(pos.below()))) {
            updateVerticalType(level, pos);
        }
    }

    private void updateVerticalNeighbors(Level level, BlockPos pos) {
        updateVerticalType(level, pos.above());
        updateVerticalType(level, pos.below());
    }

    private static void updateVerticalType(Level level, BlockPos pos) {
        BlockState state = level.getBlockState(pos);
        if (!(state.getBlock() instanceof OverheadPillarBlock pillar)) return;
        VerticalType updated = pillar.verticalTypeAt(level, pos);
        BlockState next = state.setValue(VERTICAL_TYPE, updated);
        // 只向上传递朝向，补齐两段之间的空格时以下段为准，避免上下互相覆盖。
        if (pillar.directional) {
            Direction below = pillar.connectedFacing(level.getBlockState(pos.below()));
            if (below != null) next = next.setValue(FACING, below);
        }
        if (state != next) {
            level.setBlock(pos, next, Block.UPDATE_CLIENTS | Block.UPDATE_NEIGHBORS);
        }
    }

    @Nullable
    private Direction connectedFacing(BlockState state) {
        return connectsVertically(state) && state.hasProperty(FACING) ? state.getValue(FACING) : null;
    }

    private VerticalType verticalTypeAt(BlockGetter level, BlockPos pos) {
        boolean hasAbove = connectsVertically(level.getBlockState(pos.above()));
        boolean hasBelow = connectsVertically(level.getBlockState(pos.below()));
        BlockState below = level.getBlockState(pos.below());
        return verticalTypeFor(hasAbove, hasBelow, below.isSolidRender(level, pos.below()));
    }

    /** 旧版四态规则（纯函数，便于测试）：上下连接 + 下方是否为有效实体支撑。 */
    public static VerticalType verticalTypeFor(boolean connectsAbove, boolean connectsBelow,
                                               boolean belowIsSolidSupport) {
        if (connectsAbove && connectsBelow) {
            return VerticalType.MIDDLE;
        }
        if (connectsBelow) {
            return VerticalType.TOP;
        }
        if (connectsAbove) {
            // 旧版：仅上方连接时，下方是有效实体支撑才算底部，否则是悬空的中间段。
            return belowIsSolidSupport ? VerticalType.BOTTOM : VerticalType.MIDDLE;
        }
        return VerticalType.SINGLE;
    }

    /** 旧版放置朝向规则（纯函数）：可继承朝向优先，否则方柱取玩家反向、圆柱朝东。 */
    public static Direction facingForPlacement(@Nullable Direction inheritedFacing, boolean directional,
                                               Direction playerFacing) {
        if (inheritedFacing != null) {
            return inheritedFacing;
        }
        return directional ? playerFacing.getOpposite() : Direction.EAST;
    }

    private boolean connectsVertically(BlockState state) {
        return state.is(this) || state.is(OVERHEAD_PILLAR_MIDDLE);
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
        return switch (state.getValue(VERTICAL_TYPE)) {
            case BOTTOM -> modelBottom;
            case TOP -> modelTop;
            case MIDDLE, SINGLE -> modelMiddle;
        };
    }

    @Override
    public List<ResourceLocation> modelsFor(BlockState state) {
        if (modelBottomBase != null && state.getValue(VERTICAL_TYPE) == VerticalType.BOTTOM) {
            return List.of(modelBottom, modelBottomBase);
        }
        return OverheadStateModel.super.modelsFor(state);
    }

    @Override
    public Matrix4f modelTransform(BlockState state, OverheadModelPose.Adjustment adjustment) {
        // blockstate 角度：east=0、south=90、west=180、north=270；圆柱没有 facing 变体，保持 0。
        int yaw = directional ? Math.floorMod((int) state.getValue(FACING).toYRot() + 90, 360) : 0;
        return OverheadStateModel.blockTransform(yaw, false, adjustment);
    }

    public static BlockReg<OverheadPillarBlock> createRegistration(String id, @Nullable JsonObject params) {
        ResourceLocation middle = readModel(id, params, "model_middle", null);
        if (middle == null) {
            throw new IllegalArgumentException(id + ": model_middle is required");
        }
        ResourceLocation bottom = readModel(id, params, "model_bottom", middle);
        ResourceLocation bottomBase = readModel(id, params, "model_bottom_base", null);
        ResourceLocation top = readModel(id, params, "model_top", middle);
        boolean directional = params != null && params.has("directional") && !params.get("directional").isJsonNull()
                && params.get("directional").getAsBoolean();
        boolean hSteel = ResourceLocation.parse(id).getPath().equals("overhead_square_pillar_steel");
        BlockReg<OverheadPillarBlock> registration = BlockReg.of(id, properties -> hSteel
                ? new HSteelPillar(properties, middle, bottom, top, bottomBase)
                : new OverheadPillarBlock(properties, middle, bottom, top, bottomBase, directional));
        registration.withBlockItem(id, () -> BlockItem::new);
        return registration;
    }

    private static final class HSteelPillar extends OverheadPillarBlock implements IWrenchable {
        HSteelPillar(Properties properties, ResourceLocation middle, ResourceLocation bottom,
                     ResourceLocation top, @Nullable ResourceLocation base) {
            super(properties, middle, bottom, top, base, true);
        }

        @Override
        public BlockState rotate(BlockState state, Rotation rotation) {
            return state.setValue(FACING, rotation.rotate(state.getValue(FACING)));
        }

        @Override
        public BlockState getRotatedBlockState(BlockState state, Direction face) {
            return rotate(state, Rotation.CLOCKWISE_90);
        }

        @Override
        public InteractionResult onWrenched(BlockState state, UseOnContext context) {
            Level level = context.getLevel();
            BlockPos clicked = context.getClickedPos();
            if (level.isClientSide) return InteractionResult.SUCCESS;
            // 从柱底旋转，沿用邻居更新向整根柱子同步朝向。
            BlockPos bottom = clicked;
            while (level.getBlockState(bottom.below()).is(this)) bottom = bottom.below();
            BlockState rotated = getRotatedBlockState(level.getBlockState(bottom), context.getClickedFace());
            if (level.setBlockAndUpdate(bottom, rotated)) IWrenchable.playRotateSound(level, clicked);
            return InteractionResult.SUCCESS;
        }

        @Override
        public InteractionResult onSneakWrenched(BlockState state, UseOnContext context) {
            return InteractionResult.PASS;
        }
    }

    @Nullable
    private static ResourceLocation readModel(String id, @Nullable JsonObject params, String key,
                                              @Nullable ResourceLocation fallback) {
        if (params == null || !params.has(key) || params.get(key).isJsonNull()) return fallback;
        return ResourceLocation.parse(params.get(key).getAsString());
    }

    public enum VerticalType implements StringRepresentable {
        TOP("top"),
        MIDDLE("middle"),
        BOTTOM("bottom"),
        SINGLE("single");

        private final String name;

        VerticalType(String name) {
            this.name = name;
        }

        @Override
        public String getSerializedName() {
            return name;
        }
    }
}
