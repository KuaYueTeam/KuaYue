package cn.kycraft.kuayue.interlocking.design;

import static cn.kycraft.kuayue.interlocking.design.RelayPlant.*;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.network.PacketDistributor;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;

import java.util.HashSet;
import java.util.UUID;

/** One settled rack per server tick. No per-block motion packets or separate sound packets. */
record RelayRackSync(BlockPos origin, Direction front, UUID rack, Delta delta)
        implements CustomPacketPayload {
    static final Type<RelayRackSync> TYPE = new Type<>(RelayEquipment.id("relay_rack"));

    @Override
    public Type<RelayRackSync> type() {
        return TYPE;
    }

    /** Bit 0 represents the leftmost relay viewed from the front. */
    static final class Delta {
        private static final int WIDTH = RelayPlan.HOLES, MASK = (1 << WIDTH) - 1;
        private final int[] present = new int[RelayPlan.LAYERS], up = new int[RelayPlan.LAYERS];
        private int rows;
        int pickup, release;

        void changed(int row, boolean moved, boolean energized) {
            rows |= 1 << row;
            if (moved) {
                if (energized) pickup++;
                else release++;
            }
        }

        void put(int row, int hole, boolean energized) {
            present[row] |= 1 << hole;
            if (energized) up[row] |= 1 << hole;
        }

        int status(int row, int hole) {
            if ((rows & (1 << row)) == 0) return -1;
            int bit = 1 << hole;
            return (present[row] & bit) == 0 ? 0 : (up[row] & bit) == 0 ? 1 : 2;
        }

        void write(FriendlyByteBuf out) {
            out.writeByte(pickup);
            out.writeByte(release);
            out.writeShort(rows);
            // Concatenate the two 10-bit maps of each dirty layer, padding only the final byte.
            int pending = 0, bits = 0;
            for (int row = 0; row < RelayPlan.LAYERS; row++) {
                if ((rows & (1 << row)) == 0) continue;
                pending |= (present[row] | up[row] << WIDTH) << bits;
                bits += WIDTH * 2;
                while (bits >= 8) {
                    out.writeByte(pending);
                    pending >>>= 8;
                    bits -= 8;
                }
            }
            if (bits > 0) out.writeByte(pending);
        }

        static Delta read(FriendlyByteBuf in) {
            var d = new Delta();
            d.pickup = in.readUnsignedByte();
            d.release = in.readUnsignedByte();
            d.rows = in.readUnsignedShort();
            int pending = 0, bits = 0;
            for (int row = 0; row < RelayPlan.LAYERS; row++) {
                if ((d.rows & (1 << row)) == 0) continue;
                while (bits < WIDTH * 2) {
                    pending |= in.readUnsignedByte() << bits;
                    bits += 8;
                }
                d.present[row] = pending & MASK;
                d.up[row] = (pending >>> WIDTH) & MASK;
                pending >>>= WIDTH * 2;
                bits -= WIDTH * 2;
            }
            return d;
        }
    }

    static final StreamCodec<FriendlyByteBuf, RelayRackSync> CODEC =
            StreamCodec.of(
                    (b, r) -> {
                        b.writeBlockPos(r.origin);
                        b.writeByte(r.front.get2DDataValue());
                        b.writeUUID(r.rack);
                        r.delta.write(b);
                    },
                    b ->
                            new RelayRackSync(
                                    b.readBlockPos(),
                                    Direction.from2DDataValue(b.readUnsignedByte()),
                                    b.readUUID(),
                                    Delta.read(b)));

    record RequestFace(BlockPos pos) implements CustomPacketPayload {
        static final Type<RequestFace> TYPE = new Type<>(RelayEquipment.id("relay_face_request"));
        public Type<RequestFace> type() { return TYPE; }
    }

    static void register(RegisterPayloadHandlersEvent e) {
        e.registrar("1").playToServer(RequestFace.TYPE, StreamCodec.of(
                (b, msg) -> b.writeBlockPos(msg.pos), b -> new RequestFace(b.readBlockPos())),
                (msg, ctx) -> ctx.enqueueWork(() -> {
                    if (!(ctx.player() instanceof ServerPlayer player)) return;
                    var level = player.serverLevel();
                    var chunk = new ChunkPos(msg.pos);
                    if (!level.hasChunkAt(msg.pos)
                            || !level.getChunkSource().chunkMap.getPlayers(chunk, false).contains(player)) return;
                    if (level.getBlockEntity(msg.pos) instanceof RelayTile tile)
                        player.connection.send(net.minecraft.network.protocol.game.ClientboundBlockEntityDataPacket.create(tile));
                }));
        e.registrar("1").playToClient(TYPE, CODEC, (r, c) -> r.apply(c.player().level()));
    }

    static void send(ServerLevel level, Unit u, Delta delta) {
        // One cabinet may straddle a chunk boundary. Count each listener only once.
        var a = new ChunkPos(u.origin());
        var b = new ChunkPos(u.at(1, 0));
        var watchers = new HashSet<ServerPlayer>();
        var map = level.getChunkSource().chunkMap;
        if (level.hasChunkAt(u.origin())) watchers.addAll(map.getPlayers(a, false));
        if (!a.equals(b) && level.hasChunkAt(u.at(1, 0))) watchers.addAll(map.getPlayers(b, false));
        if (watchers.isEmpty()) return;
        var packet = new RelayRackSync(u.origin(), u.front(), u.id(), delta);
        for (var player : watchers) PacketDistributor.sendToPlayer(player, packet);
    }

    private void apply(Level level) {
        var right = front.getCounterClockWise();
        boolean visible = false;
        for (int col = 0; col < 2; col++) {
            var base = origin.relative(right, col);
            if (!level.hasChunkAt(base)) continue;
            for (int row = 0; row < 3; row++)
                if (level.getBlockEntity(base.above(row)) instanceof RelayTile t
                        && rack.equals(t.rackId)) {
                    t.patch(delta);
                    visible = true;
                }
        }
        if (!visible) return;
        var center =
                origin.getCenter()
                        .add(Vec3.atLowerCornerOf(right.getNormal()).scale(.5))
                        .add(0, 1, 0);
        play(level, center, PICKUP, delta.pickup);
        play(level, center, RELEASE, delta.release);
    }

    static final SoundEvent[] PICKUP = sounds("pickup"), RELEASE = sounds("release");

    private static SoundEvent[] sounds(String motion) {
        var sounds = new SoundEvent[8];
        for (int i = 0; i < sounds.length; i++)
            sounds[i] =
                    SoundEvent.createVariableRangeEvent(
                            RelayEquipment.id("relay/" + motion + "_" + (i + 1)));
        return sounds;
    }

    static int grade(int count) {
        if (count < 1) return 0;
        if (count <= 3) return count;
        if (count <= 5) return 4;
        if (count <= 8) return 5;
        if (count <= 12) return 6;
        if (count <= 20) return 7;
        return 8;
    }

    private static void play(Level level, Vec3 center, SoundEvent[] sounds, int count) {
        if (count > 0)
            level.playLocalSound(
                    center.x,
                    center.y,
                    center.z,
                    sounds[grade(count) - 1],
                    SoundSource.BLOCKS,
                    1,
                    1,
                    false);
    }
}
