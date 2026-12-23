package cn.kycraft.kuayue.overhead_line.network;

import cn.kycraft.kuayue.KuaYue;
import cn.kycraft.kuayue.overhead_line.block.support.EndWeight;
import cn.kycraft.kuayue.overhead_line.block.support.HangerAdjustment;
import cn.kycraft.kuayue.overhead_line.block.support.OverheadModelPose;
import net.minecraft.core.BlockPos;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;

import java.util.Objects;
import java.util.function.Consumer;

/** Small editing protocol, with client-only screen code supplied by the client bootstrap. */
@EventBusSubscriber(modid = KuaYue.MODID)
public final class HangerEditNetwork {
    private static Consumer<Open> openClient = ignored -> {};
    private static Consumer<State> stateClient = ignored -> {};
    private HangerEditNetwork() {}

    public static void setClientHandlers(Consumer<Open> open, Consumer<State> state) {
        openClient = Objects.requireNonNull(open);
        stateClient = Objects.requireNonNull(state);
    }

    @SubscribeEvent
    public static void register(RegisterPayloadHandlersEvent event) {
        event.registrar("4") // v4 carries counterweight settings.
                .playToClient(Equipment.TYPE, Equipment.CODEC, (data, context) ->
                        context.enqueueWork(() -> EndWeight.receive(data.json())))
                .playToClient(Open.TYPE, Open.CODEC, (data, context) ->
                        context.enqueueWork(() -> openClient.accept(data)))
                .playToClient(State.TYPE, State.CODEC, (data, context) ->
                        context.enqueueWork(() -> stateClient.accept(data)))
                .playToServer(Edit.TYPE, Edit.CODEC, (data, context) -> context.enqueueWork(() -> {
                    if (context.player() instanceof ServerPlayer player) HangerEditService.edit(player, data);
                }));
    }

    public record Equipment(String json) implements CustomPacketPayload {
        public static final Type<Equipment> TYPE = new Type<>(id("end_weight_equipment"));
        public static final StreamCodec<RegistryFriendlyByteBuf, Equipment> CODEC =
                StreamCodec.of((buf, data) -> buf.writeUtf(data.json()), buf -> new Equipment(buf.readUtf()));
        public Type<Equipment> type() { return TYPE; }
    }

    public record Open(BlockPos pos, ResourceLocation variant, HangerAdjustment adjustment,
                       OverheadModelPose.Adjustment rootAdjustment, BlockState state, long token)
            implements CustomPacketPayload {
        public static final Type<Open> TYPE = new Type<>(id("hanger_open"));
        public static final StreamCodec<RegistryFriendlyByteBuf, Open> CODEC = new StreamCodec<>() {
            public Open decode(RegistryFriendlyByteBuf b) {
                return new Open(b.readBlockPos(), b.readResourceLocation(), readEdit(b), readRoot(b), readState(b), b.readLong());
            }
            public void encode(RegistryFriendlyByteBuf b, Open v) {
                b.writeBlockPos(v.pos); b.writeResourceLocation(v.variant); writeEdit(b, v.adjustment);
                writeRoot(b, v.rootAdjustment); writeState(b, v.state); b.writeLong(v.token);
            }
        };
        public Type<Open> type() { return TYPE; }
    }

    public record Edit(BlockPos pos, ResourceLocation variant, HangerAdjustment adjustment,
                       long token, int revision, boolean finish) implements CustomPacketPayload {
        public static final Type<Edit> TYPE = new Type<>(id("hanger_edit"));
        public static final StreamCodec<RegistryFriendlyByteBuf, Edit> CODEC = new StreamCodec<>() {
            public Edit decode(RegistryFriendlyByteBuf b) {
                return new Edit(b.readBlockPos(), b.readResourceLocation(), readEdit(b), b.readLong(), b.readVarInt(), b.readBoolean());
            }
            public void encode(RegistryFriendlyByteBuf b, Edit v) {
                b.writeBlockPos(v.pos); b.writeResourceLocation(v.variant); writeEdit(b, v.adjustment);
                b.writeLong(v.token); b.writeVarInt(v.revision); b.writeBoolean(v.finish);
            }
        };
        public Type<Edit> type() { return TYPE; }
        /** Only explicit Save requests apply; finish=true merely abandons the editor session. */
        public boolean appliesChanges() { return !finish; }
    }

    public record State(BlockPos pos, ResourceLocation variant, HangerAdjustment adjustment,
                        OverheadModelPose.Adjustment rootAdjustment, BlockState state,
                        long token, int revision, boolean accepted, String message) implements CustomPacketPayload {
        public static final Type<State> TYPE = new Type<>(id("hanger_state"));
        public static final StreamCodec<RegistryFriendlyByteBuf, State> CODEC = new StreamCodec<>() {
            public State decode(RegistryFriendlyByteBuf b) {
                return new State(b.readBlockPos(), b.readResourceLocation(), readEdit(b), readRoot(b), readState(b),
                        b.readLong(), b.readVarInt(), b.readBoolean(), b.readUtf(512));
            }
            public void encode(RegistryFriendlyByteBuf b, State v) {
                b.writeBlockPos(v.pos); b.writeResourceLocation(v.variant); writeEdit(b, v.adjustment);
                writeRoot(b, v.rootAdjustment); writeState(b, v.state); b.writeLong(v.token);
                b.writeVarInt(v.revision); b.writeBoolean(v.accepted); b.writeUtf(v.message, 512);
            }
        };
        public Type<State> type() { return TYPE; }
    }

    private static ResourceLocation id(String path) { return ResourceLocation.fromNamespaceAndPath(KuaYue.MODID, path); }
    private static HangerAdjustment readEdit(RegistryFriendlyByteBuf b) {
        return new HangerAdjustment(b.readFloat(), b.readFloat(), b.readFloat(), b.readFloat(),
                b.readFloat(), b.readFloat(), b.readUnsignedByte());
    }
    private static void writeEdit(RegistryFriendlyByteBuf b, HangerAdjustment value) {
        b.writeFloat(value.lengthScale()); b.writeFloat(value.lift()); b.writeFloat(value.zDegrees()); b.writeFloat(value.offset());
        b.writeFloat(value.heightC()); b.writeFloat(value.heightM()); b.writeByte(value.flags());
    }
    private static OverheadModelPose.Adjustment readRoot(RegistryFriendlyByteBuf b) {
        return new OverheadModelPose.Adjustment(new Vec3(b.readDouble(), b.readDouble(), b.readDouble()),
                b.readFloat(), new Vec3(b.readDouble(), b.readDouble(), b.readDouble()));
    }
    private static void writeRoot(RegistryFriendlyByteBuf b, OverheadModelPose.Adjustment value) {
        var t = value.translation(); var s = value.scale();
        b.writeDouble(t.x); b.writeDouble(t.y); b.writeDouble(t.z); b.writeFloat(value.yawDegrees());
        b.writeDouble(s.x); b.writeDouble(s.y); b.writeDouble(s.z);
    }
    private static BlockState readState(RegistryFriendlyByteBuf b) {
        return Block.stateById(b.readVarInt());
    }
    private static void writeState(RegistryFriendlyByteBuf b, BlockState state) { b.writeVarInt(Block.getId(state)); }
}
