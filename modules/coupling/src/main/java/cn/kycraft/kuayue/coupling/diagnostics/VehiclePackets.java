package cn.kycraft.kuayue.coupling.diagnostics;

import cn.kycraft.kuayue.coupling.attachment.EndPort.Flow;
import cn.kycraft.kuayue.coupling.diagnostics.VehicleBus.*;

import com.lowdragmc.lowdraglib2.gui.holder.ModularUIContainerMenu;

import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;

import java.util.*;

public final class VehiclePackets {
    private VehiclePackets() {}

    /** No client-provided vehicle or carriage index. Server repeats the actual hit test. */
    public record Inspect() implements CustomPacketPayload {
        static final Type<Inspect> TYPE =
                new Type<>(ResourceLocation.parse("kuayue:inspect_carriage"));

        public Type<Inspect> type() {
            return TYPE;
        }
    }

    public record Event(
            ResourceLocation bus,
            long tick,
            long sequence,
            UUID source,
            ResourceLocation type,
            String text) {}

    public record Update(
            int menu,
            UUID carriage,
            int index,
            int count,
            boolean physical,
            String train,
            List<ResourceLocation> removed,
            List<Sample> changed,
            List<Event> events)
            implements CustomPacketPayload {
        static final Type<Update> TYPE =
                new Type<>(ResourceLocation.parse("kuayue:vehicle_diagnostics"));

        public Type<Update> type() {
            return TYPE;
        }
    }

    public static void register(RegisterPayloadHandlersEvent event) {
        var registrar = event.registrar("1");
        registrar.playToServer(
                Inspect.TYPE,
                StreamCodec.unit(new Inspect()),
                (packet, ctx) -> {
                    if (ctx.player() instanceof ServerPlayer player)
                        VehicleMonitor.inspectTrain(player);
                });
        registrar.playToClient(
                Update.TYPE,
                StreamCodec.of(VehiclePackets::write, VehiclePackets::read),
                (packet, ctx) -> {
                    if (ctx.player().containerMenu instanceof ModularUIContainerMenu m
                            && m.containerId == packet.menu
                            && m.uiHolder instanceof VehicleMonitor inspector)
                        inspector.accept(packet);
                });
    }

    private static void text(net.minecraft.network.FriendlyByteBuf buf, String s) {
        buf.writeUtf(s.substring(0, Math.min(128, s.length())), 128);
    }

    public static void write(RegistryFriendlyByteBuf b, Update p) {
        b.writeVarInt(p.menu);
        b.writeUUID(p.carriage);
        b.writeVarInt(p.index);
        b.writeVarInt(p.count);
        b.writeBoolean(p.physical);
        text(b, p.train);
        b.writeCollection(p.removed, (buf, id) -> buf.writeResourceLocation(id));
        b.writeCollection(
                p.changed,
                (buf, s) -> {
                    buf.writeResourceLocation(s.id());
                    buf.writeCollection(
                            s.ends(),
                            (out, e) -> {
                                out.writeUUID(e.id());
                                out.writeBlockPos(e.pos());
                                out.writeByte(
                                        (e.front() ? 1 : 0)
                                                | (e.open() ? 2 : 0)
                                                | (e.exposed() ? 4 : 0)
                                                | (e.linked() ? 8 : 0)
                                                | (e.passes() ? 16 : 0)
                                                | (e.flow() == Flow.IN ? 32 : 0)
                                                | (e.flow() == Flow.OUT ? 64 : 0));
                                out.writeNullable(e.peer(), (o, id) -> o.writeResourceLocation(id));
                            });
                    buf.writeCollection(
                            s.devices(),
                            (out, d) -> {
                                out.writeUUID(d.id());
                                text(out, d.label());
                                text(out, d.state());
                            });
                    buf.writeCollection(
                            s.values(),
                            (out, r) -> {
                                text(out, r.key());
                                out.writeDouble(r.value());
                                out.writeVarInt(r.drivers());
                            });
                });
        b.writeCollection(
                p.events,
                (out, e) -> {
                    out.writeResourceLocation(e.bus);
                    out.writeVarLong(e.tick);
                    out.writeVarLong(e.sequence);
                    out.writeUUID(e.source);
                    out.writeResourceLocation(e.type);
                    text(out, e.text);
                });
    }

    public static Update read(RegistryFriendlyByteBuf b) {
        return new Update(
                b.readVarInt(),
                b.readUUID(),
                b.readVarInt(),
                b.readVarInt(),
                b.readBoolean(),
                b.readUtf(128),
                b.readList(buf -> buf.readResourceLocation()),
                b.readList(
                        buf ->
                                new Sample(
                                        buf.readResourceLocation(),
                                        buf.readList(
                                                in -> {
                                                    var id = in.readUUID();
                                                    var pos = in.readBlockPos();
                                                    int bits = in.readUnsignedByte();
                                                    return new Terminal(
                                                            id,
                                                            pos,
                                                            (bits & 1) != 0,
                                                            (bits & 2) != 0,
                                                            (bits & 4) != 0,
                                                            (bits & 8) != 0,
                                                            (bits & 16) != 0,
                                                            in.readNullable(
                                                                    it ->
                                                                            it
                                                                                    .readResourceLocation()),
                                                            (bits & 32) != 0
                                                                    ? Flow.IN
                                                                    : (bits & 64) != 0
                                                                            ? Flow.OUT
                                                                            : Flow.STILL);
                                                }),
                                        buf.readList(
                                                in ->
                                                        new Device(
                                                                in.readUUID(),
                                                                in.readUtf(128),
                                                                in.readUtf(128))),
                                        buf.readList(
                                                in ->
                                                        new Reading(
                                                                in.readUtf(128),
                                                                in.readDouble(),
                                                                in.readVarInt())))),
                b.readList(
                        in ->
                                new Event(
                                        in.readResourceLocation(),
                                        in.readVarLong(),
                                        in.readVarLong(),
                                        in.readUUID(),
                                        in.readResourceLocation(),
                                        in.readUtf(128))));
    }
}
