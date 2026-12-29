package cn.kycraft.kuayue.parts.core.panel.signage;

import cn.kycraft.kuayue.KuaYue;
import cn.kycraft.kuayue.parts.core.panel.TrainPanelBlock;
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
    private final PanelSignage.Holder holder;

    private TrainPanelSignageHost(Level level, BlockPos pos, BlockState state, HostDescription description,
                                  PanelSignage.Holder holder) {
        this.level = level;
        this.pos = pos.immutable();
        this.state = state;
        this.description = description;
        this.holder = holder;
    }

    /** Resolves only panels whose current entity can store the document without replacement. */
    public static Optional<SignageHost> resolve(Level level, BlockPos pos, BlockState state) {
        Set<ResourceLocation> supported = supportedTypesFor(state);
        if (supported.isEmpty() || !(level.getBlockEntity(pos) instanceof PanelSignage.Holder holder)) {
            return Optional.empty();
        }
        Direction facing = state.hasProperty(TrainPanelBlock.FACING)
                ? state.getValue(TrainPanelBlock.FACING)
                : Direction.NORTH;
        HostDescription description = new HostDescription(
                supported,
                List.of(SignageSurface.exterior(facing))
        );
        return Optional.of(new TrainPanelSignageHost(level, pos, state, description, holder));
    }

    /** Whether this panel needs document storage even when placed without a sign. */
    public static boolean supportsSignage(BlockState state) {
        return !supportedTypesFor(state).isEmpty();
    }

    /** Returns the editable document types allowed by the panel tags and built-in names. */
    public static Set<ResourceLocation> supportedTypesFor(BlockState state) {
        if (!(state.getBlock() instanceof TrainPanelBlock)) return Set.of();
        String path = BuiltInRegistries.BLOCK.getKey(state.getBlock()).getPath();
        if (state.is(BOTTOM_PANEL_TAG) || path.contains("panel_bottom") || path.contains("bottom_panel")
                || path.contains("panel_symbol_marshalled")) {
            return Set.of(SignageTypes.LAQUERED_BOARD, SignageTypes.CARRIAGE_TYPE);
        }
        if (state.is(FLOOR_TAG) || path.contains("floor")) {
            return Set.of(SignageTypes.SPEED_SIGN);
        }
        if (state.is(UPPER_PANEL_TAG) || path.contains("panel_top") || path.contains("upper_panel")
                || path.contains("panel_mid")) {
            return Set.of(SignageTypes.CARRIAGE_NUMBER);
        }
        return Set.of();
    }

    @Override
    public HostDescription describe() {
        return description;
    }

    @Override
    public HostSnapshot read() {
        return holder.signage().snapshot();
    }

    @Override
    public CommitResult commit(ServerPlayer player, HostSnapshot expected, SignageDocument replacement) {
        if (replacement == null || !description.supports(replacement.typeId())) {
            return CommitResult.UNSUPPORTED_TYPE;
        }
        if (player == null || player.level() != level
                || player.distanceToSqr(pos.getX() + 0.5, pos.getY() + 0.5, pos.getZ() + 0.5) > 64.0) {
            return CommitResult.DENIED;
        }
        if (level.getBlockState(pos) != state || level.getBlockEntity(pos) != holder) {
            return CommitResult.STALE_SNAPSHOT;
        }
        PanelSignage signage = holder.signage();
        if (expected != null && expected.revision() != signage.snapshot().revision()) {
            return CommitResult.STALE_SNAPSHOT;
        }
        signage.setDocument(replacement);
        return CommitResult.ACCEPTED;
    }
}
