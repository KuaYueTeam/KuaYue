package cn.kycraft.kuayue.overhead_line.network;

import cn.kycraft.kuayue.KuaYue;
import cn.kycraft.kuayue.overhead_line.block.support.HangerAdjustment;
import cn.kycraft.kuayue.overhead_line.block.support.HangerCatalog;
import cn.kycraft.kuayue.overhead_line.block.support.OverheadModelBlockEntity;
import cn.kycraft.kuayue.overhead_line.block.support.OverheadModelPose;
import cn.kycraft.kuayue.overhead_line.block.support.variants.ModelledOverheadSupportBlock;
import cn.kycraft.kuayue.overhead_line.save.OverheadLineSavedData;
import cn.kycraft.kuayue.overhead_line.wire.OverheadLineEndpoint;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.Property;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.event.server.ServerStoppedEvent;
import net.neoforged.neoforge.network.PacketDistributor;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ThreadLocalRandom;

/** Authoritative editing of an existing hanger; never edits the stored wire identities or refunds. */
@EventBusSubscriber(modid = KuaYue.MODID)
public final class HangerEditService {
    private static final Map<UUID, Session> SESSIONS = new HashMap<>();
    private static final ThreadLocal<Preserved> PRESERVED = new ThreadLocal<>();
    private record Preserved(Level level, BlockPos pos) {}
    private static final class Session {
        final ResourceKey<Level> dimension;
        final BlockPos pos;
        final long token;
        final String family;
        ResourceLocation variant;
        HangerAdjustment adjustment;
        OverheadModelPose.Adjustment root;
        BlockState state;
        int revision;
        long touched;
        Session(ServerPlayer player, BlockPos pos, OverheadModelBlockEntity entity, HangerCatalog.Variant variant) {
            dimension = player.level().dimension(); this.pos = pos.immutable();
            token = ThreadLocalRandom.current().nextLong(); family = variant.family();
            this.variant = variant.blockId(); adjustment = entity.hangerAdjustment(); root = entity.modelAdjustment();
            state = entity.getBlockState(); touched = player.serverLevel().getGameTime();
        }
    }
    private HangerEditService() {}

    public static boolean preservingConnections(Level level, BlockPos pos) {
        Preserved preserved = PRESERVED.get();
        return preserved != null && preserved.level == level && preserved.pos.equals(pos);
    }

    public static void open(ServerPlayer player, BlockPos pos) {
        ServerLevel level = player.serverLevel();
        if (!canEdit(player, pos) || !player.getMainHandItem().isEmpty()
                || !(level.getBlockEntity(pos) instanceof OverheadModelBlockEntity entity)) return;
        var variant = HangerCatalog.find(entity.getBlockState());
        if (variant == null) return;
        SESSIONS.entrySet().removeIf(entry -> !entry.getValue().dimension.equals(level.dimension())
                ? false : level.getGameTime() - entry.getValue().touched > 36000);
        Session session = new Session(player, pos, entity, variant);
        SESSIONS.put(player.getUUID(), session);
        // The real player turns north once on opening; editing never changes the block's facing.
        player.connection.teleport(player.getX(), player.getY(), player.getZ(), 180f, player.getXRot());
        player.setYBodyRot(180f); player.setYHeadRot(180f);
        PacketDistributor.sendToPlayer(player, new HangerEditNetwork.Open(pos, variant.blockId(),
                entity.hangerAdjustment(), entity.modelAdjustment(), entity.getBlockState(), session.token));
    }

    private static boolean canEdit(ServerPlayer player, BlockPos pos) {
        return player.isAlive() && !player.isSpectator() && player.mayBuild()
                && player.distanceToSqr(pos.getX() + .5, pos.getY() + .5, pos.getZ() + .5) <= 64
                && player.serverLevel().hasChunkAt(pos) && player.serverLevel().mayInteract(player, pos);
    }

    public static void edit(ServerPlayer player, HangerEditNetwork.Edit request) {
        Session session = SESSIONS.get(player.getUUID());
        if (session == null || session.token != request.token() || !session.pos.equals(request.pos())
                || !session.dimension.equals(player.level().dimension())) return;
        // Session close is a cancellation, even if a client accidentally includes a newer draft.
        // It must precede every validation/mutation path below.
        if (!request.appliesChanges()) {
            SESSIONS.remove(player.getUUID(), session);
            return;
        }
        if (request.revision() <= session.revision) return;
        session.revision = request.revision();
        session.touched = player.serverLevel().getGameTime();
        try {
            if (!canEdit(player, session.pos)) { reject(player, session, "目标已超出编辑范围"); return; }
            ServerLevel level = player.serverLevel();
            if (!(level.getBlockEntity(session.pos) instanceof OverheadModelBlockEntity entity)
                    || !entity.getBlockState().equals(session.state)
                    || !entity.hangerAdjustment().equals(session.adjustment)
                    || !entity.modelAdjustment().equals(session.root)) {
                reject(player, session, "挂架已被其他操作修改，请重新打开"); return;
            }
            if (!HangerCatalog.sameFamily(session.variant, request.variant())) {
                reject(player, session, "只能切换同一大写字母组的挂架"); return;
            }
            var target = HangerCatalog.find(request.variant());
            if (target == null || !BuiltInRegistries.BLOCK.containsKey(target.blockId())) {
                reject(player, session, "目标型号未注册"); return;
            }
            if (!session.family.equals(target.family())) {
                reject(player, session, "挂架分组已变化，请重新打开"); return;
            }
            var support = target.support();
            BlockState next = copyProperties(entity.getBlockState(), support.defaultBlockState());
            String connectionError = connectionError(level, session.pos, support, next, session.root, request.adjustment());
            if (connectionError != null) { reject(player, session, connectionError); return; }
            // Validate composed lift before any replacement.
            new OverheadModelPose.Adjustment(session.root.translation().add(0, request.adjustment().lift(), 0),
                    session.root.yawDegrees(), session.root.scale());
            var before = entity.getBlockState();
            if (!before.is(support)) {
                Preserved prior = PRESERVED.get();
                PRESERVED.set(new Preserved(level, session.pos));
                try {
                    // Do not publish the replacement's default pose. The complete BE edit is
                    // written below before the single client/neighbor notification.
                    if (!level.setBlock(session.pos, next, Block.UPDATE_KNOWN_SHAPE)) {
                        reject(player, session, "型号切换失败"); return;
                    }
                    if (!(level.getBlockEntity(session.pos) instanceof OverheadModelBlockEntity)) {
                        level.setBlock(session.pos, before, Block.UPDATE_KNOWN_SHAPE);
                        if (level.getBlockEntity(session.pos) instanceof OverheadModelBlockEntity restored) {
                            restored.applyHangerEdit(session.root, session.adjustment, next);
                        }
                        reject(player, session, "未能创建挂架数据，已恢复原型号"); return;
                    }
                } finally {
                    if (prior == null) PRESERVED.remove(); else PRESERVED.set(prior);
                }
                entity = (OverheadModelBlockEntity) level.getBlockEntity(session.pos);
            }
            entity.applyHangerEdit(session.root, request.adjustment(), before);
            session.variant = request.variant(); session.adjustment = entity.hangerAdjustment();
            session.state = entity.getBlockState();
            send(player, session, true, "已保存");
        } catch (IllegalArgumentException invalid) {
            reject(player, session, "调节参数无效");
        }
    }

    private static String connectionError(ServerLevel level, BlockPos pos, ModelledOverheadSupportBlock target,
                                           BlockState state, OverheadModelPose.Adjustment root, HangerAdjustment edit) {
        var data = OverheadLineSavedData.STORAGE.get(level.dimension());
        if (!data.isReadable()) return "线路存档暂不可编辑";
        var links = data.connections(level.dimension())
                .filter(link -> link.from().blockPos().equals(pos) || link.to().blockPos().equals(pos)).toList();
        if (links.size() > target.getConnectionMax()) return "目标型号的接线容量不足";
        for (var link : links) {
            var endpoint = link.from().blockPos().equals(pos) ? link.from() : link.to();
            if (!validAnchor(target, state, pos, endpoint, root, edit)) return "目标型号不支持已有接线挂点";
        }
        return null;
    }

    private static boolean validAnchor(ModelledOverheadSupportBlock target, BlockState state, BlockPos pos,
                                        OverheadLineEndpoint endpoint, OverheadModelPose.Adjustment root,
                                        HangerAdjustment edit) {
        if (!endpoint.named()) return false;
        var main = target.resolveEditedAnchor(pos, state, endpoint.bone(), root, edit);
        if (main.isEmpty()) return false;
        if (endpoint.contactBone() == null) return true;
        var contact = target.resolveEditedAnchor(pos, state, endpoint.contactBone(), root, edit);
        return contact.isPresent() && contact.get().distanceToSqr(main.get()) >= 1.0e-8;
    }

    public static BlockState copyProperties(BlockState from, BlockState target) {
        for (var property : from.getProperties()) target = copyProperty(from, target, property);
        return target;
    }
    private static <T extends Comparable<T>> BlockState copyProperty(BlockState from, BlockState to, Property<T> property) {
        return to.hasProperty(property) ? to.setValue(property, from.getValue(property)) : to;
    }

    private static void reject(ServerPlayer player, Session session, String message) {
        if (player.serverLevel().hasChunkAt(session.pos)
                && player.serverLevel().getBlockEntity(session.pos) instanceof OverheadModelBlockEntity current
                && HangerCatalog.find(current.getBlockState()) != null) {
            session.variant = BuiltInRegistries.BLOCK.getKey(current.getBlockState().getBlock());
            session.state = current.getBlockState(); session.adjustment = current.hangerAdjustment();
            session.root = current.modelAdjustment();
        }
        send(player, session, false, message);
    }
    private static void send(ServerPlayer player, Session session, boolean accepted, String message) {
        PacketDistributor.sendToPlayer(player, new HangerEditNetwork.State(session.pos, session.variant,
                session.adjustment, session.root, session.state, session.token, session.revision, accepted, message));
    }
    @SubscribeEvent public static void logout(PlayerEvent.PlayerLoggedOutEvent event) {
        SESSIONS.remove(event.getEntity().getUUID());
    }
    @SubscribeEvent public static void serverStopped(ServerStoppedEvent event) { SESSIONS.clear(); }
}
