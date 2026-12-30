package cn.kycraft.kuayue.overhead_line.network;

import cn.kycraft.kuayue.KuaYue;
import cn.kycraft.kuayue.overhead_line.block.support.HangerRig;
import cn.kycraft.kuayue.overhead_line.block.support.HangerAdjustment;
import cn.kycraft.kuayue.overhead_line.block.support.HangerCatalog;
import cn.kycraft.kuayue.overhead_line.block.support.OverheadModelBlockEntity;
import cn.kycraft.kuayue.overhead_line.block.support.OverheadModelPose;
import cn.kycraft.kuayue.overhead_line.block.support.variants.ModelledOverheadSupportBlock;
import cn.kycraft.kuayue.overhead_line.save.OverheadLineSavedData;
import cn.kycraft.kuayue.overhead_line.wire.OverheadLineAnchors;
import cn.kycraft.kuayue.overhead_line.wire.OverheadLineRecalculator;
import cn.kycraft.kuayue.overhead_line.wire.OverheadLineRecalculator.Replacement;
import cn.kycraft.kuayue.overhead_line.wire.OverheadLineSync;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.Property;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.event.server.ServerStoppedEvent;
import net.neoforged.neoforge.network.PacketDistributor;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ThreadLocalRandom;

/** Authoritative editing of an existing hanger; never edits the stored wire identities or refunds. */
@EventBusSubscriber(modid = KuaYue.MODID)
public final class HangerEditService {
    private static final Map<UUID, Session> SESSIONS = new HashMap<>();
    private static final class Session {
        final ResourceKey<Level> dimension;
        final BlockPos pos;
        final long token;
        ResourceLocation variant;
        HangerAdjustment adjustment;
        OverheadModelPose.Adjustment root;
        BlockState state;
        int revision;
        int replyRevision;
        long touched;
        Session(ServerPlayer player, BlockPos pos, OverheadModelBlockEntity entity, HangerCatalog.Variant variant) {
            dimension = player.level().dimension(); this.pos = pos.immutable();
            token = ThreadLocalRandom.current().nextLong();
            this.variant = variant.blockId(); adjustment = entity.hangerAdjustment(); root = entity.modelAdjustment();
            state = entity.getBlockState(); touched = player.serverLevel().getGameTime();
        }
    }
    private HangerEditService() {}


    public static void open(ServerPlayer player, BlockPos pos) {
        ServerLevel level = player.serverLevel();
        if (!canEdit(player, pos) || !player.getMainHandItem().isEmpty()
                || !(level.getBlockEntity(pos) instanceof OverheadModelBlockEntity entity)) return;
        var variant = HangerCatalog.find(entity.getBlockState());
        if (variant == null || cn.kycraft.kuayue.overhead_line.block.support.OverheadSupportType.find(entity.getBlockState()) != null) return;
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
        session.replyRevision = request.revision();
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
            if (!session.variant.equals(request.variant())) {
                reject(player, session, "挂架型号不可更改"); return;
            }
            var support = HangerCatalog.find(session.variant).support();
            var rig = HangerRig.forModel(support.model());
            if (rig == null || !rig.accepts(request.adjustment())) {
                reject(player, session, "调节参数超出型号允许范围"); return;
            }
            BlockState next = entity.getBlockState();
            Prepared prepared = prepareConnectionUpdate(level, session.pos, support, next, session.root, request.adjustment());
            if (prepared.failed()) { reject(player, session, prepared.error()); return; }
            // Validate composed lift before committing.
            new OverheadModelPose.Adjustment(session.root.translation().add(0, request.adjustment().lift(), 0),
                    session.root.yawDegrees(), session.root.scale());
            if (!OverheadLineSync.replaceAll(level, prepared.replacements())) {
                entity.applyHangerEdit(session.root, session.adjustment, next);
                reject(player, session, "线路存档暂不可编辑"); return;
            }
            entity.applyHangerEdit(session.root, request.adjustment(), next);
            session.revision = request.revision();
            session.variant = request.variant(); session.adjustment = entity.hangerAdjustment();
            session.state = entity.getBlockState();
            send(player, session, true, "已保存");
        } catch (IllegalArgumentException invalid) {
            reject(player, session, "调节参数无效");
        }
    }

    private record Prepared(String error, List<Replacement> replacements) {
        static Prepared rejected(String error) {
            return new Prepared(error, List.of());
        }

        boolean failed() {
            return error != null;
        }
    }

    private static Prepared prepareConnectionUpdate(ServerLevel level, BlockPos pos, ModelledOverheadSupportBlock target,
                                                     BlockState state, OverheadModelPose.Adjustment root,
                                                     HangerAdjustment edit) {
        var data = OverheadLineSavedData.STORAGE.get(level.dimension());
        if (!data.isReadable()) return Prepared.rejected("线路存档暂不可编辑");
        var links = data.connections(level.dimension())
                .filter(link -> link.from().blockPos().equals(pos) || link.to().blockPos().equals(pos)).toList();
        for (var kind : cn.kycraft.kuayue.overhead_line.wire.OverheadLineWireKind.values()) {
            if (cn.kycraft.kuayue.overhead_line.wire.WireConnectionRules.countTouching(links, pos, kind)
                    > target.getConnectionMax()) return Prepared.rejected("目标型号的接线容量不足");
        }
        var outcome = OverheadLineRecalculator.recalculate(links, pos,
                endpoint -> OverheadLineAnchors.resolveEdited(target, pos, state, endpoint, root, edit),
                endpoint -> OverheadLineAnchors.resolveServer(level, endpoint));
        if (outcome.failed()) {
            return Prepared.rejected(switch (outcome.error()) {
                case OverheadLineRecalculator.ERROR_ANCHOR -> "目标型号不支持已有接线挂点";
                case OverheadLineRecalculator.ERROR_REMOTE -> "连接另一端挂架不可用或区块未加载";
                default -> "调整后线路长度超出允许范围";
            });
        }
        return new Prepared(null, outcome.replacements());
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
                session.adjustment, session.root, session.state, session.token, session.replyRevision, accepted, message));
    }
    @SubscribeEvent public static void logout(PlayerEvent.PlayerLoggedOutEvent event) {
        SESSIONS.remove(event.getEntity().getUUID());
    }
    @SubscribeEvent public static void serverStopped(ServerStoppedEvent event) { SESSIONS.clear(); }
}
