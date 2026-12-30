package cn.kycraft.kuayue.overhead_line.wire;

import cn.kycraft.kuayue.overhead_line.block.line.OverheadLineConnection;
import cn.kycraft.kuayue.overhead_line.block.support.WeightCell;
import cn.kycraft.kuayue.overhead_line.block.support.variants.NormalOverheadSupportBlock;
import cn.kycraft.kuayue.overhead_line.save.OverheadLineSavedData.AddResult;
import cn.kycraft.kuayue.overhead_line.save.OverheadLineSavedData;
import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.InteractionResultHolder;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.context.UseOnContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;

import java.util.List;


/** Shared two-click installation flow for railway and ordinary wires. */
public abstract class Allwires extends Item {
    private final OverheadLineWireKind kind;
    private final double wireDia;

    protected Allwires(Properties properties, OverheadLineWireKind kind, double wireDia) {
        super(properties);
        this.kind = kind;
        this.wireDia = WireDiameter.requireValid(wireDia);
    }

    protected boolean canInstall(ItemStack stack) {
        return true;
    }

    protected boolean straight(ItemStack stack) {
        return false;
    }

    /** Filters physical anchors consistently for placement and client preview. */
    public boolean acceptsAnchor(OverheadLineEndpoint endpoint) {
        return true;
    }

    public final OverheadLineWireKind kind() { return kind; }
    public final boolean acceptsItem(ItemStack stack) { return canInstall(stack); }
    public final boolean isStraight(ItemStack stack) { return straight(stack); }

    /** Redirect a WeightCell click to its owning support, never to another assembly. */
    static BlockPos resolveSupportPos(BlockPos clicked, @Nullable BlockPos weightCellOwner) {
        return weightCellOwner != null ? weightCellOwner : clicked;
    }

    @Override
    public InteractionResultHolder<ItemStack> use(Level level, Player player, InteractionHand hand) {
        if (player.isShiftKeyDown()) {
            if (player instanceof ServerPlayer server) WireSelectionService.cancel(server);
            return InteractionResultHolder.sidedSuccess(player.getItemInHand(hand), level.isClientSide);
        }
        return super.use(level, player, hand);
    }

    @Override
    public final InteractionResult useOn(UseOnContext context) {
        Level level = context.getLevel();
        var player = context.getPlayer();
        if (player != null && player.isShiftKeyDown()) {
            if (player instanceof ServerPlayer server) WireSelectionService.cancel(server);
            return InteractionResult.sidedSuccess(level.isClientSide());
        }
        BlockPos pos = context.getClickedPos();
        BlockState state = level.getBlockState(pos);
        if (state.getBlock() instanceof WeightCell) {
            var cellHit = WeightCell.hit(level, pos, context.getClickLocation());
            if (cellHit == null) {
                if (player instanceof ServerPlayer server) showMessage(server, ChatFormatting.RED, "owner_missing");
                return InteractionResult.FAIL;
            }
            pos = resolveSupportPos(pos, cellHit.be().getBlockPos());
            state = level.getBlockState(pos);
        }
        if (player == null || !(state.getBlock() instanceof NormalOverheadSupportBlock)) {
            return InteractionResult.PASS;
        }
        if (!WireCompatibility.accepts(state, kind)) {
            if (player instanceof ServerPlayer server)
                showMessage(server, ChatFormatting.RED, "wrong_type");
            return InteractionResult.FAIL;
        }
        ItemStack used = context.getItemInHand();
        if (!canInstall(used)) {
            if (player instanceof ServerPlayer server)
                showMessage(server, ChatFormatting.RED, "unusable_wire");
            return InteractionResult.FAIL;
        }

        if (level instanceof ServerLevel serverLevel && player instanceof ServerPlayer server) {
            var origin = kind == OverheadLineWireKind.STEEL_STRING ? context.getClickLocation() : server.getEyePosition();
            var candidates = OverheadLineAnchors.installationCandidates(serverLevel, pos, kind, origin)
                    .stream().filter(this::acceptsAnchor).toList();
            if (candidates.isEmpty()) {
                showMessage(server, "missing_anchor");
                return InteractionResult.FAIL;
            }
            selectEndpoint(serverLevel, server, candidates, straight(used), used, origin);
        }
        return InteractionResult.sidedSuccess(level.isClientSide());
    }

    private void selectEndpoint(ServerLevel level, ServerPlayer player, List<OverheadLineEndpoint> candidates,
                                boolean straight, ItemStack used, Vec3 origin) {
        var data = OverheadLineSavedData.STORAGE.get(level.dimension());
        if (!data.isReadable()) {
            WireSelectionService.clear(player);
            showMessage(player, "storage_unavailable");
            return;
        }
        var current = candidates.getFirst();
        var selection = WireSelectionService.requireItem(player, this);
        OverheadLineEndpoint first = selection == null ? null : selection.endpoint();
        if (first == null || !first.dimension().equals(current.dimension())) {
            // First click selects the same physical slot the preview highlights: nearest available,
            // falling back to the first candidate only when every slot is already occupied.
            boolean exclusive = kind.usesElectronicSlots()
                    && OverheadLineAnchors.exclusiveElectronicSlots(level, current.blockPos());
            current = OverheadLineAnchors.retainOrAvailable(null, candidates, kind, data, exclusive);
            WireSelectionService.select(player, this, current, origin);
            showMessage(player, "first_selected", current.blockPos().toString(), String.valueOf(current.bone()));
            return;
        }
        // A selected support can be replaced between clicks. Never load a remote chunk here.
        if (level.hasChunkAt(first.blockPos())
                && !WireCompatibility.accepts(level.getBlockState(first.blockPos()), kind)) {
            WireSelectionService.clear(player);
            showMessage(player, ChatFormatting.RED, "wrong_type");
            return;
        }
        if (first.blockPos().equals(current.blockPos())) {
            showMessage(player, "same_support");
            return;
        }

        var firstCandidates = OverheadLineAnchors.installationCandidates(level, first.blockPos(), kind,
                selection.origin()).stream().filter(this::acceptsAnchor).toList();
        if (firstCandidates.isEmpty()) {
            WireSelectionService.clear(player);
            showMessage(player, "first_invalid");
            return;
        }
        var currentCandidates = candidates;
        boolean electronic = kind.usesElectronicSlots();
        boolean firstExclusive = electronic && OverheadLineAnchors.exclusiveElectronicSlots(level, first.blockPos());
        boolean currentExclusive = electronic && OverheadLineAnchors.exclusiveElectronicSlots(level, current.blockPos());
        // Keep the hanger chosen by the first click on a composite support while that exact arm
        // remains a free candidate; otherwise fall back to the nearest available candidate. When
        // all slots are occupied, let the authoritative add below return the normal duplicate or
        // capacity outcome without consuming items or changing existing connections.
        first = OverheadLineAnchors.retainOrAvailable(first, firstCandidates, kind, data, firstExclusive);
        current = OverheadLineAnchors.retainOrAvailable(current, currentCandidates, kind, data, currentExclusive);
        var firstSupport = OverheadLineAnchors.resolveLoaded(level, first, kind);
        var currentSupport = OverheadLineAnchors.resolveLoaded(level, current, kind);
        if (firstSupport == null || currentSupport == null) {
            WireSelectionService.clear(player);
            showMessage(player, ChatFormatting.RED, "anchor_unavailable");
            return;
        }

        // Sample the current support poses only when the line is actually installed.
        // Canonicalize before computing stations so choosing the supports in reverse installs the same span.
        boolean firstIsFrom = Long.compare(first.blockPos().asLong(), current.blockPos().asLong()) < 0;
        var from = firstIsFrom ? first : current;
        var to = firstIsFrom ? current : first;
        var fromSupport = firstIsFrom ? firstSupport : currentSupport;
        var toSupport = firstIsFrom ? currentSupport : firstSupport;
        var material = kind.primaryMaterial();
        OverheadLineConnection connection;
        try {
            var installation = OverheadLineAnchors.Span.between(fromSupport, toSupport).install(material);
            connection = new OverheadLineConnection(from, to, kind, material, straight, wireDia, installation);
        } catch (IllegalArgumentException error) {
            showMessage(player, "invalid_span");
            return;
        }

        // Snapshot what this installation actually uses before the connection is stored. Creative
        // installs consume nothing, so they store an empty refund instead of an item.
        boolean infiniteMaterials = player.hasInfiniteMaterials();
        var refund = installRefund(used, infiniteMaterials);
        var result = OverheadLineSync.add(level, connection, refund, used,
                fromSupport.connectionMax(), toSupport.connectionMax());
        settleInstall(result, used, infiniteMaterials);
        switch (result) {
            case STORAGE_UNAVAILABLE -> {
                WireSelectionService.clear(player);
                showMessage(player, "storage_unavailable");
            }
            case ADDED -> {
                // Only a connection that was actually stored costs an item; every failure above
                // leaves the held stack untouched.
                WireSelectionService.clear(player);
                showMessage(player, "connected", first.blockPos().toString(), current.blockPos().toString());
            }
            case DUPLICATE -> {
                WireSelectionService.clear(player);
                showMessage(player, "duplicate");
            }
            case SAME_SUPPORT -> showMessage(player, "same_support");
            case BOTH_FULL -> {
                WireSelectionService.clear(player);
                showMessage(player, "both_full");
            }
            case FROM_FULL, TO_FULL -> {
                boolean firstIsFull = (result == AddResult.FROM_FULL) == firstIsFrom;
                if (firstIsFull) WireSelectionService.clear(player);
                int max = firstIsFull ? firstSupport.connectionMax() : currentSupport.connectionMax();
                showMessage(player, firstIsFull ? "first_full" : "second_full", max);
            }
        }
    }

    static void showMessage(ServerPlayer player, String key, Object... args) {
        showMessage(player, ChatFormatting.GREEN, key, args);
    }

    static void showMessage(ServerPlayer player, ChatFormatting color, String key, Object... args) {
        player.displayClientMessage(Component.translatable("kuayue.overhead_line.wire." + key, args)
                .withStyle(color), true);
    }

    /**
     * Snapshot of the stack an installation actually uses. The count is fixed to one so a stored
     * span always returns a single wire item, and the data components are preserved. Creative
     * installs consume nothing, so they store {@link ItemStack#EMPTY} instead.
     */
    static ItemStack installRefund(ItemStack used, boolean infiniteMaterials) {
        return infiniteMaterials || used.isEmpty() ? ItemStack.EMPTY : used.copyWithCount(1);
    }

    /**
     * Charges one item from the stack that was actually used, but only when the connection was
     * actually added. Every other outcome (duplicate, capacity, invalid support, unreadable storage)
     * leaves the held stack untouched, and creative mode never pays.
     */
    static void settleInstall(AddResult result, ItemStack used, boolean infiniteMaterials) {
        if (result == AddResult.ADDED) chargeInstall(used, infiniteMaterials);
    }

    /**
     * Charges one item from the stack that was actually used. Passing a {@code null} entity to
     * {@link ItemStack#consume(int, net.minecraft.world.entity.LivingEntity)} shrinks the stack,
     * which is the same creative-safe behaviour used by the player overload.
     */
    private static void chargeInstall(ItemStack used, boolean infiniteMaterials) {
        if (!infiniteMaterials) used.consume(1, null);
    }
}
