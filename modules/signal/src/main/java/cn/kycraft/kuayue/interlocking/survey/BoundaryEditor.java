package cn.kycraft.kuayue.interlocking.survey;

import cn.kycraft.kuayue.spi.ModuleService;

import cn.kycraft.kuayue.interlocking.signal.passing.PassingSignalBlockEntity;

import com.simibubi.create.AllItems;
import com.simibubi.create.content.trains.graph.*;
import com.simibubi.create.content.trains.track.*;

import net.minecraft.core.*;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.chat.Component;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.*;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.event.tick.PlayerTickEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;
import net.neoforged.neoforge.network.PacketDistributor;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;

import java.util.*;
import java.util.function.Consumer;

/** The server resolves positions. A client can only accept the last offered edit. */
@EventBusSubscriber(modid = "kuayue")
public final class BoundaryEditor {
    enum Op {
        PICK,
        HOVER,
        APPLY,
        RELEASE,
        CLOSE
    }

    enum Mode {
        EDIT,
        LIST,
        CLOSED,
        OFFER
    }

    record Request(Op op, BlockPos pos, BezierTrackPointLocation curve, UUID token)
            implements CustomPacketPayload {
        static final Type<Request> TYPE =
                new Type<>(ResourceLocation.parse("kuayue:boundary_edit"));

        @Override
        public Type<Request> type() {
            return TYPE;
        }
    }

    record Row(UUID id, Vec3 at, String name, boolean missing) {}

    record View(Mode mode, BlockPos pos, List<Row> rows, String hint, int color, UUID token)
            implements CustomPacketPayload {
        static final Type<View> TYPE = new Type<>(ResourceLocation.parse("kuayue:boundary_view"));

        @Override
        public Type<View> type() {
            return TYPE;
        }
    }

    static final ModuleService<Consumer<View>> receive =
            new ModuleService<>("测绘切点");

    public static void register(RegisterPayloadHandlersEvent event) {
        var registrar = event.registrar("1");
        StreamCodec<RegistryFriendlyByteBuf, Request> request =
                StreamCodec.of(
                        (b, m) -> {
                            b.writeEnum(m.op);
                            b.writeBlockPos(m.pos);
                            b.writeNullable(m.curve, BezierTrackPointLocation.STREAM_CODEC);
                            b.writeNullable(m.token, (buf, id) -> buf.writeUUID(id));
                        },
                        b ->
                                new Request(
                                        b.readEnum(Op.class),
                                        b.readBlockPos(),
                                        b.readNullable(BezierTrackPointLocation.STREAM_CODEC),
                                        b.readNullable(RegistryFriendlyByteBuf::readUUID)));
        StreamCodec<RegistryFriendlyByteBuf, View> view =
                StreamCodec.of(
                        (b, m) -> {
                            b.writeEnum(m.mode);
                            b.writeBlockPos(m.pos);
                            b.writeCollection(
                                    m.rows,
                                    (buf, row) -> {
                                        buf.writeUUID(row.id);
                                        buf.writeVec3(row.at);
                                        buf.writeUtf(row.name);
                                        buf.writeBoolean(row.missing);
                                    });
                            b.writeUtf(m.hint);
                            b.writeInt(m.color);
                            b.writeNullable(m.token, (buf, id) -> buf.writeUUID(id));
                        },
                        b ->
                                new View(
                                        b.readEnum(Mode.class),
                                        b.readBlockPos(),
                                        b.readList(
                                                buf ->
                                                        new Row(
                                                                buf.readUUID(),
                                                                buf.readVec3(),
                                                                buf.readUtf(),
                                                                buf.readBoolean())),
                                        b.readUtf(),
                                        b.readInt(),
                                        b.readNullable(RegistryFriendlyByteBuf::readUUID)));
        registrar.playToClient(View.TYPE, view, (m, c) -> receive.require().accept(m));
        registrar.playToServer(
                Request.TYPE,
                request,
                (m, c) -> {
                    if (c.player() instanceof ServerPlayer p) {
                        var reply = handle(p, m);
                        if (reply != null) PacketDistributor.sendToPlayer(p, reply);
                    }
                });
    }

    private record Offer(UUID token, BoundaryLinks.Link link, boolean remove) {}

    private static final class Session {
        final ServerLevel level;
        final BlockPos sign;
        final Mode mode;
        final int slot;
        BoundaryLinks.Link first;
        Offer offer;

        Session(ServerPlayer p, BlockPos pos, Mode mode) {
            level = p.serverLevel();
            sign = pos;
            this.mode = mode;
            slot = p.getInventory().selected;
        }

        boolean valid(ServerPlayer p) {
            if (p.serverLevel() != level
                    || !p.isAlive()
                    || p.isSpectator()
                    || !p.mayBuild()
                    || p.containerMenu != p.inventoryMenu
                    || slot != p.getInventory().selected) return false;
            var stack = p.getMainHandItem();
            if (sign == null) return stack.getItem() instanceof BoundarySignItem;
            return level.mayInteract(p, sign)
                    && (mode == Mode.LIST
                            ? stack.isEmpty() && p.canInteractWithBlock(sign, 1)
                            : AllItems.WRENCH.isIn(stack));
        }
    }

    private static final Map<ServerPlayer, Session> sessions = new WeakHashMap<>();

    private static void tell(ServerPlayer player, String text) {
        player.displayClientMessage(Component.literal(text), true);
    }

    static void open(ServerPlayer p, BlockPos pos, boolean list) {
        if (!p.canInteractWithBlock(pos, 0)) return;
        var prior = sessions.get(p);
        if (prior != null && prior.valid(p) && pos.equals(prior.sign)) {
            close(p);
            return;
        }
        var s = new Session(p, pos.immutable(), list ? Mode.LIST : Mode.EDIT);
        if (!s.valid(p)) return;
        sessions.put(p, s);
        send(p, s);
    }

    private static void send(ServerPlayer p, Session s) {
        var data = BoundaryLinks.get(s.level);
        var rows =
                data.index.targets(s.sign).stream()
                        .map(
                                link -> {
                                    String current = data.refresh(link);
                                    return new Row(
                                            link.bindingId(),
                                            link.at().xyz(),
                                            current == null ? link.title() : current,
                                            current == null);
                                })
                        .toList();
        PacketDistributor.sendToPlayer(p, new View(s.mode, s.sign, rows, "", 0, null));
    }

    private static void update(ServerLevel level, BlockPos sign) {
        sessions.forEach(
                (p, s) -> {
                    if (s.level == level && sign.equals(s.sign)) {
                        s.offer = null;
                        send(p, s);
                    }
                });
    }

    static void removed(ServerLevel level, BlockPos pos) {
        for (var e : List.copyOf(sessions.entrySet()))
            if (e.getValue().level == level && pos.equals(e.getValue().sign)) close(e.getKey());
    }

    private static void close(ServerPlayer p) {
        var old = sessions.remove(p);
        if (old != null && old.sign != null)
            PacketDistributor.sendToPlayer(
                    p, new View(Mode.CLOSED, old.sign, List.of(), "", 0, null));
    }

    @SubscribeEvent
    public static void tick(PlayerTickEvent.Post e) {
        if (e.getEntity() instanceof ServerPlayer p) {
            var s = sessions.get(p);
            if (s != null && !s.valid(p)) close(p);
        }
    }

    /** Reconcile changes only after Create has finished iterating and migrating its points. */
    @SubscribeEvent
    public static void maintainBoundaries(ServerTickEvent.Post event) {
        for (var level : event.getServer().getAllLevels())
            BoundaryLinks.get(level).tick(level);
    }

    @SubscribeEvent
    public static void logout(PlayerEvent.PlayerLoggedOutEvent e) {
        if (e.getEntity() instanceof ServerPlayer p) sessions.remove(p);
    }

    private static BoundaryLinks.Link target(
            ServerPlayer p, BlockPos pos, BezierTrackPointLocation curve) {
        var level = p.serverLevel();
        if (!p.mayBuild()
                || p.isSpectator()
                || !level.hasChunkAt(pos)
                || !level.mayInteract(p, pos)) return null;
        var be = level.getBlockEntity(pos);
        var state = level.getBlockState(pos);
        TrackGraphLocation loc;
        if (curve != null) {
            if (!(be instanceof TrackBlockEntity track)) return null;
            var c = track.getConnections().get(curve.curveTarget());
            if (c == null || curve.segment() < 0 || curve.segment() >= c.getSegmentCount())
                return null;
            loc =
                    TrackGraphHelper.getBezierGraphLocationAt(
                            level, pos, Direction.AxisDirection.POSITIVE, curve);
            if (loc == null) return null;
            var at = CreateSurveyRails.point(loc).xyz();
            if (p.getEyePosition().distanceTo(at) > p.blockInteractionRange()
                    || !level.mayInteract(p, BlockPos.containing(at))) return null;
        } else if (!p.canInteractWithBlock(pos, 0)) return null;
        else if (be instanceof PassingSignalBlockEntity device) {
            if (!device.target().hasValidTrack() || device.signal() == null) return null;
            loc = device.target().determineGraphLocation();
            if (loc == null) return null;
            return BoundaryLinks.select(loc, device.signal());
        } else if (be
                instanceof cn.kycraft.kuayue.interlocking.signal.entry.StationEntryBlockEntity) {
            throw new IllegalArgumentException("进站信号机已是测绘边界");
        } else if (state.getBlock() instanceof ITrackBlock track) {
            var axis = track.getNearestTrackAxis(level, pos, state, p.getLookAngle());
            loc =
                    TrackGraphHelper.getGraphLocationAt(
                            level, pos, axis.getSecond(), axis.getFirst());
        } else return null;
        return loc == null ? null : BoundaryLinks.select(loc, null);
    }

    static void choose(ServerPlayer p, BlockPos pos, BezierTrackPointLocation curve) {
        var s = new Session(p, null, Mode.EDIT);
        if (!s.valid(p)) return;
        sessions.remove(p);
        try {
            s.first = target(p, pos, curve);
            if (s.first == null) {
                tell(p, "请选择通过信号机或普通钢轨");
                return;
            }
            if (BoundaryLinks.get(s.level).index.owner(s.first.address()) != null) {
                tell(p, "该点已绑定管界标");
                return;
            }
            sessions.put(p, s);
            tell(p, "已选择 " + s.first.title() + " · 请放置信号管界标");
        } catch (IllegalArgumentException ex) {
            tell(p, ex.getMessage());
        }
    }

    static BoundaryLinks.Link pending(ServerPlayer player) {
        var s = sessions.get(player);
        if (s == null || !s.valid(player) || s.first == null) {
            tell(player, "请先右击通过信号机或钢轨");
            return null;
        }
        return s.first;
    }

    static void placed(ServerPlayer p, BlockPos pos, BoundaryLinks.Link target) {
        sessions.remove(p);
        if (p.serverLevel().getBlockState(pos).getBlock() instanceof BoundarySign
                && !BoundaryLinks.get(p.serverLevel()).bind(pos, target))
            tell(p, "目标已变化，管界标为空。请用扳手重新绑定");
    }

    static View handle(ServerPlayer p, Request req) {
        if (req.op == Op.PICK) {
            choose(p, req.pos, req.curve);
            return null;
        }
        var s = sessions.get(p);
        if (s == null || s.sign == null) return null;
        if (req.op == Op.CLOSE || !s.valid(p)) {
            close(p);
            return null;
        }
        var data = BoundaryLinks.get(s.level);
        if (s.mode == Mode.LIST) {
            if (req.op == Op.RELEASE
                    && s.sign.equals(req.pos)
                    && req.token != null
                    && data.remove(s.sign, req.token)) update(s.level, s.sign);
            return null;
        }
        if (req.op != Op.HOVER && req.op != Op.APPLY) return null;
        try {
            var link = target(p, req.pos, req.curve);
            if (link == null) throw new IllegalArgumentException("请选择通过信号机或钢轨");
            if (req.op == Op.APPLY) {
                var offer = s.offer;
                s.offer = null;
                if (offer == null
                        || !offer.token.equals(req.token)
                        || !offer.link.address().equals(link.address())
                        || !Objects.equals(offer.link.installation(), link.installation())) {
                    tell(p, "目标已变化，请重新指向");
                    return null;
                }
                boolean ok =
                        offer.remove
                                ? data.remove(s.sign, offer.link.bindingId())
                                : data.bind(s.sign, link);
                if (!ok) tell(p, "绑定已变化，请重新指向");
                update(s.level, s.sign);
                return null;
            }
            var owner = data.index.owner(link.address());
            if (owner != null && !owner.equals(s.sign))
                throw new IllegalArgumentException("已绑定其他管界标");
            var existing =
                    data.index.targets(s.sign).stream()
                            .filter(t -> t.address().equals(link.address()))
                            .findFirst()
                            .orElse(null);
            if (existing != null && !Objects.equals(existing.installation(), link.installation()))
                throw new IllegalArgumentException("原设备已失联，请在管界标列表解除");
            boolean remove = existing != null;
            s.offer = new Offer(UUID.randomUUID(), remove ? existing : link, remove);
            return new View(
                    Mode.OFFER,
                    req.pos,
                    List.of(new Row(link.bindingId(), link.at().xyz(), link.title(), false)),
                    (remove ? "－ 解除 " : "＋ 绑定 ") + link.title(),
                    remove ? 0x489CFF : 0x56D387,
                    s.offer.token);
        } catch (IllegalArgumentException ex) {
            s.offer = null;
            return new View(Mode.OFFER, req.pos, List.of(), ex.getMessage(), 0xFF6655, null);
        }
    }
}
