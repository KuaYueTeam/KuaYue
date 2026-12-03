package cn.kycraft.kuayue.overhead_line.wire;

import cn.kycraft.kuayue.overhead_line.block.line.OverheadLineConnection;
import cn.kycraft.kuayue.overhead_line.block.support.variants.NormalOverheadSupportBlock;
import cn.kycraft.kuayue.overhead_line.physics.WireSpanSimulation;
import cn.kycraft.kuayue.overhead_line.save.OverheadLineSavedData.AddResult;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.context.UseOnContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;

import java.util.Map;
import java.util.WeakHashMap;

/** Shared two-click installation flow for railway and ordinary wires. */
public abstract class Allwires extends Item {
    private final OverheadLineWireKind kind;
    private final double wireDia;
    private final Map<ServerPlayer, OverheadLineEndpoint> firstSelections = new WeakHashMap<>();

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

    @Override
    public final InteractionResult useOn(UseOnContext context) {
        Level level = context.getLevel();
        BlockPos pos = context.getClickedPos();
        BlockState state = level.getBlockState(pos);
        if (context.getPlayer() == null || !(state.getBlock() instanceof NormalOverheadSupportBlock)) {
            return InteractionResult.PASS;
        }
        ItemStack used = context.getItemInHand();
        if (!canInstall(used)) return InteractionResult.FAIL;

        var endpoint = OverheadLineAnchors.forInstallation(level, pos, kind);
        if (level instanceof ServerLevel serverLevel && context.getPlayer() instanceof ServerPlayer player) {
            var support = OverheadLineAnchors.resolveLoaded(serverLevel, endpoint, kind);
            if (support == null) {
                player.sendSystemMessage(Component.literal("这个支架缺少该线材需要的挂点骨骼"));
                return InteractionResult.FAIL;
            }
            selectEndpoint(serverLevel, player, endpoint, support, straight(used), used);
        }
        return InteractionResult.sidedSuccess(level.isClientSide());
    }

    private void selectEndpoint(ServerLevel level, ServerPlayer player, OverheadLineEndpoint current,
                                OverheadLineAnchors.Resolved currentSupport, boolean straight, ItemStack used) {
        OverheadLineEndpoint first = firstSelections.get(player);
        if (first == null || !first.dimension().equals(current.dimension())) {
            firstSelections.put(player, current);
            player.sendSystemMessage(Component.literal("已选择第一个挂点：" + current.blockPos() + " / " + current.bone()));
            return;
        }
        if (first.blockPos().equals(current.blockPos())) {
            player.sendSystemMessage(Component.literal("这是同一个支架，请选择另一个支架"));
            return;
        }

        var firstSupport = OverheadLineAnchors.resolveLoaded(level, first, kind);
        if (firstSupport == null) {
            firstSelections.remove(player);
            player.sendSystemMessage(Component.literal("第一个挂点已失效或区块未加载，请重新选点"));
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
            var pins = new WireSpanSimulation.Endpoints(fromSupport.primary(), toSupport.primary(),
                    fromSupport.contact(), toSupport.contact());
            var installation = WireSpanSimulation.install(pins, material);
            connection = new OverheadLineConnection(from, to, kind, material, straight, wireDia, installation);
        } catch (IllegalArgumentException error) {
            player.sendSystemMessage(Component.literal("挂点几何无效或线长超出范围，请另选支架（最大 512 格）"));
            return;
        }

        // Snapshot what this installation actually uses before the connection is stored. Creative
        // installs consume nothing, so they store an empty refund instead of an item.
        boolean infiniteMaterials = player.hasInfiniteMaterials();
        var refund = installRefund(used, infiniteMaterials);
        var result = OverheadLineSync.add(level, connection, refund,
                fromSupport.connectionMax(), toSupport.connectionMax());
        settleInstall(result, used, infiniteMaterials);
        switch (result) {
            case STORAGE_UNAVAILABLE -> {
                firstSelections.remove(player);
                player.sendSystemMessage(Component.literal("此维度的接触网存档无法读取，暂时不能接线"));
            }
            case ADDED -> {
                // Only a connection that was actually stored costs an item; every failure above
                // leaves the held stack untouched.
                firstSelections.remove(player);
                player.sendSystemMessage(Component.literal("已建立连接：" + first.blockPos() + " → " + current.blockPos()));
            }
            case DUPLICATE -> {
                firstSelections.remove(player);
                player.sendSystemMessage(Component.literal("这条连接已经存在"));
            }
            case SAME_SUPPORT -> player.sendSystemMessage(Component.literal("这是同一个支架，请选择另一个支架"));
            case BOTH_FULL -> {
                firstSelections.remove(player);
                player.sendSystemMessage(Component.literal("两个支架均已达到连接上限，请重新选点"));
            }
            case FROM_FULL, TO_FULL -> {
                boolean firstIsFull = (result == AddResult.FROM_FULL) == firstIsFrom;
                if (firstIsFull) firstSelections.remove(player);
                int max = firstIsFull ? firstSupport.connectionMax() : currentSupport.connectionMax();
                player.sendSystemMessage(Component.literal((firstIsFull ? "第一个" : "第二个")
                        + "支架已达到连接上限（" + max + "），"
                        + (firstIsFull ? "请重新选点" : "请另选第二个支架")));
            }
        }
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
