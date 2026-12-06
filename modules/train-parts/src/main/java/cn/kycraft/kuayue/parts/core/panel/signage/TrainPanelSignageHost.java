package cn.kycraft.kuayue.parts.core.panel.signage;

import cn.kycraft.kuayue.KuaYue;
import cn.kycraft.kuayue.parts.core.panel.TrainPanelBlock;
import cn.kycraft.kuayue.parts.core.panel.TrainPanelProperties;
import cn.kycraft.kuayue.spi.signage.CommitResult;
import cn.kycraft.kuayue.spi.signage.HostDescription;
import cn.kycraft.kuayue.spi.signage.HostSnapshot;
import cn.kycraft.kuayue.spi.signage.SignageDocument;
import cn.kycraft.kuayue.spi.signage.SignageHost;
import cn.kycraft.kuayue.spi.signage.SignageSurface;
import cn.kycraft.kuayue.spi.signage.SignageTypes;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.tags.TagKey;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;

import java.util.List;
import java.util.Optional;
import java.util.Set;

/**
 * {@link SignageHost} implementation for editable {@link TrainPanelBlock} surfaces.
 */
public final class TrainPanelSignageHost implements SignageHost {

    private static final TagKey<Block> BOTTOM_PANEL_TAG =
            TagKey.create(Registries.BLOCK, ResourceLocation.fromNamespaceAndPath(KuaYue.MODID, "panel/bottom_panel"));
    private static final TagKey<Block> FLOOR_TAG =
            TagKey.create(Registries.BLOCK, ResourceLocation.fromNamespaceAndPath(KuaYue.MODID, "panel/floor"));
    private static final TagKey<Block> UPPER_PANEL_TAG =
            TagKey.create(Registries.BLOCK, ResourceLocation.fromNamespaceAndPath(KuaYue.MODID, "panel/upper_panel"));

    private final Level level;
    private final BlockPos pos;
    private final BlockState state;
    private final HostDescription description;

    private TrainPanelSignageHost(Level level, BlockPos pos, BlockState state, HostDescription description) {
        this.level = level;
        this.pos = pos;
        this.state = state;
        this.description = description;
    }

    public static Optional<SignageHost> resolve(Level level, BlockPos pos, BlockState state) {
        Set<ResourceLocation> supported = supportedTypesFor(state);
        if (supported.isEmpty()) {
            return Optional.empty();
        }
        Direction facing = state.hasProperty(TrainPanelBlock.FACING)
                ? state.getValue(TrainPanelBlock.FACING)
                : Direction.NORTH;
        HostDescription description = new HostDescription(
                supported,
                List.of(SignageSurface.exterior(facing))
        );
        return Optional.of(new TrainPanelSignageHost(level, pos, state, description));
    }

    public static boolean supportsSignage(BlockState state) {
        return !supportedTypesFor(state).isEmpty();
    }

    public static Set<ResourceLocation> supportedTypesFor(BlockState state) {
        if (!(state.getBlock() instanceof TrainPanelBlock)) {
            return Set.of();
        }
        if (isBottomPanel(state)) {
            return Set.of(SignageTypes.LAQUERED_BOARD, SignageTypes.CARRIAGE_TYPE);
        }
        if (isFloor(state)) {
            return Set.of(SignageTypes.SPEED_SIGN);
        }
        if (isUpperPanel(state)) {
            return Set.of(SignageTypes.CARRIAGE_NUMBER);
        }
        return Set.of();
    }

    private static boolean isBottomPanel(BlockState state) {
        if (state.is(BOTTOM_PANEL_TAG)) {
            return true;
        }
        String path = BuiltInRegistries.BLOCK.getKey(state.getBlock()).getPath();
        return path.contains("panel_bottom")
                || path.contains("bottom_panel")
                || path.contains("panel_symbol_marshalled");
    }

    private static boolean isFloor(BlockState state) {
        if (state.is(FLOOR_TAG)) {
            return true;
        }
        String path = BuiltInRegistries.BLOCK.getKey(state.getBlock()).getPath();
        return path.contains("floor");
    }

    private static boolean isUpperPanel(BlockState state) {
        if (state.is(UPPER_PANEL_TAG)) {
            return true;
        }
        String path = BuiltInRegistries.BLOCK.getKey(state.getBlock()).getPath();
        return path.contains("panel_top")
                || path.contains("upper_panel")
                || path.contains("panel_mid");
    }

    @Override
    public HostDescription describe() {
        return description;
    }

    @Override
    public HostSnapshot read() {
        BlockEntity be = level.getBlockEntity(pos);
        if (be instanceof TrainPanelSignageBlockEntity signageBe) {
            return signageBe.readSnapshot();
        }
        return new HostSnapshot(null, 0L);
    }

    @Override
    public CommitResult commit(ServerPlayer player, HostSnapshot expected, SignageDocument replacement) {
        if (replacement == null || !description.supports(replacement.typeId())) {
            return CommitResult.UNSUPPORTED_TYPE;
        }
        if (player == null || player.distanceToSqr(pos.getX() + 0.5, pos.getY() + 0.5, pos.getZ() + 0.5) > 64.0) {
            return CommitResult.DENIED;
        }
        BlockState currentState = level.getBlockState(pos);
        if (currentState.getBlock() != state.getBlock()) {
            return CommitResult.STALE_SNAPSHOT;
        }

        TrainPanelProperties.EditType targetEditType =
                TrainPanelSignageBlockEntity.signageTypeToEditType(replacement.typeId());
        if (currentState.hasProperty(TrainPanelBlock.EDIT_TYPE)
                && currentState.getValue(TrainPanelBlock.EDIT_TYPE) != targetEditType) {
            BlockState updatedState = currentState.setValue(TrainPanelBlock.EDIT_TYPE, targetEditType);
            level.setBlock(pos, updatedState, Block.UPDATE_ALL);
            currentState = updatedState;
        }

        BlockEntity be = level.getBlockEntity(pos);
        TrainPanelSignageBlockEntity signageBe;
        if (be instanceof TrainPanelSignageBlockEntity existing) {
            if (expected != null && existing.getRevision() != expected.revision()) {
                return CommitResult.STALE_SNAPSHOT;
            }
            signageBe = existing;
        } else {
            if (expected != null && expected.revision() != 0L) {
                return CommitResult.STALE_SNAPSHOT;
            }
            signageBe = new TrainPanelSignageBlockEntity(pos, currentState);
            level.setBlockEntity(signageBe);
        }

        signageBe.setDocument(replacement);
        return CommitResult.ACCEPTED;
    }
}
