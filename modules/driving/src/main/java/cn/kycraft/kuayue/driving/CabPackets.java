package cn.kycraft.kuayue.driving;

import com.lowdragmc.lowdraglib2.gui.holder.ModularUIContainerMenu;

import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;

import java.util.*;

/** The console transports identified child views without knowing their state schema. */
public final class CabPackets {
    public record Controls(int power, int direction, int brakeI, int brakeD) {
        public static Controls empty() {
            return new Controls(0, 1, 0, 0);
        }

        public static Controls of(CabState s) {
            return new Controls(s.power, s.direction, s.brakeI, s.brakeD);
        }
    }

    public record Instrument(
            UUID id,
            ResourceLocation type,
            int slot,
            long epoch,
            CompoundTag data,
            DeviceRuntime.Status status) {
        public Instrument {
            Objects.requireNonNull(id);
            Objects.requireNonNull(type);
            data = data.copy();
        }

        @Override
        public CompoundTag data() {
            return data.copy();
        }
    }

    public record View(Controls controls, CircuitPanelState circuit, List<Instrument> instruments) {
        public View {
            instruments = List.copyOf(instruments);
        }

        public static View empty() {
            return new View(Controls.empty(), CircuitPanelState.disconnected(), List.of());
        }
    }

    public record Action(int menu, UUID device, String action, int value, long epoch, long request)
            implements CustomPacketPayload {
        public static final Type<Action> TYPE =
                new Type<>(ResourceLocation.parse("kuayue:cab_action"));

        public Type<Action> type() {
            return TYPE;
        }
    }

    public record Snapshot(int menu, View view) implements CustomPacketPayload {
        public static final Type<Snapshot> TYPE =
                new Type<>(ResourceLocation.parse("kuayue:cab_view"));

        public Type<Snapshot> type() {
            return TYPE;
        }
    }

    public static void register(RegisterPayloadHandlersEvent event) {
        var registrar = event.registrar("14");
        registrar.playToServer(
                Action.TYPE,
                StreamCodec.of(
                        (b, p) -> {
                            b.writeVarInt(p.menu);
                            b.writeBoolean(p.device != null);
                            if (p.device != null) b.writeUUID(p.device);
                            b.writeUtf(p.action, 64);
                            b.writeVarInt(p.value);
                            b.writeVarLong(p.epoch);
                            b.writeVarLong(p.request);
                        },
                        b ->
                                new Action(
                                        b.readVarInt(),
                                        b.readBoolean() ? b.readUUID() : null,
                                        b.readUtf(64),
                                        b.readVarInt(),
                                        b.readVarLong(),
                                        b.readVarLong())),
                (p, c) -> {
                    if (c.player() instanceof ServerPlayer player
                            && player.containerMenu instanceof ModularUIContainerMenu menu
                            && menu.containerId == p.menu
                            && menu.uiHolder instanceof CabMenu cab
                            && cab.isStillValid(player))
                        cab.action(p.device, p.action, p.value, p.epoch, p.request);
                });
        registrar.playToClient(
                Snapshot.TYPE,
                StreamCodec.of(CabPackets::write, CabPackets::read),
                (p, c) -> {
                    if (c.player().containerMenu instanceof ModularUIContainerMenu menu
                            && menu.containerId == p.menu
                            && menu.uiHolder instanceof CabMenu cab) cab.receive(p.view);
                });
    }

    static void write(RegistryFriendlyByteBuf b, Snapshot p) {
        b.writeVarInt(p.menu);
        var v = p.view;
        var c = v.controls;
        b.writeVarInt(c.power);
        b.writeVarInt(c.direction);
        b.writeVarInt(c.brakeI);
        b.writeVarInt(c.brakeD);
        v.circuit.write(b);
        if (v.instruments.size() > 64) throw new IllegalArgumentException("Too many instruments");
        b.writeVarInt(v.instruments.size());
        for (var item : v.instruments) {
            b.writeUUID(item.id);
            b.writeResourceLocation(item.type);
            b.writeVarInt(item.slot);
            b.writeVarLong(item.epoch);
            b.writeNbt(item.data);
            b.writeEnum(item.status.lamp());
            b.writeUtf(item.status.message(), 256);
            b.writeVarLong(item.status.activityTick());
        }
    }

    static Snapshot read(RegistryFriendlyByteBuf b) {
        int menu = b.readVarInt();
        var controls = new Controls(b.readVarInt(), b.readVarInt(), b.readVarInt(), b.readVarInt());
        var circuit = CircuitPanelState.read(b);
        int count = b.readVarInt();
        if (count < 0 || count > 64) throw new IllegalArgumentException("Too many instruments");
        var items = new ArrayList<Instrument>();
        var ids = new HashSet<UUID>();
        var slots = new HashSet<Integer>();
        for (int i = 0; i < count; i++) {
            var id = b.readUUID();
            var type = b.readResourceLocation();
            int slot = b.readVarInt();
            long epoch = b.readVarLong();
            var data = Objects.requireNonNull(b.readNbt());
            if (slot < 0 || !ids.add(id) || !slots.add(slot))
                throw new IllegalArgumentException("Invalid instrument identity");
            var status =
                    new DeviceRuntime.Status(
                            b.readEnum(DeviceRuntime.Lamp.class), b.readUtf(256), b.readVarLong());
            items.add(new Instrument(id, type, slot, epoch, data, status));
        }
        return new Snapshot(menu, new View(controls, circuit, items));
    }
}
