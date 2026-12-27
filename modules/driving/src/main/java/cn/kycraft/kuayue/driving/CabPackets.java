package cn.kycraft.kuayue.driving;

import cn.kycraft.kuayue.spi.ModuleService;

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

    public record View(Controls controls, CircuitPanelState circuit, List<Instrument> instruments,
            CabPresentation desk) {
        /** Initial view with automatic window placement. */
        public View(Controls controls, CircuitPanelState circuit, List<Instrument> instruments) {
            this(controls, circuit, instruments, CabPresentation.EMPTY);
        }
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

    /** A nearby viewer receives the same instrument payload as an open cab, without controls. */
    public record Screen(int entity, net.minecraft.core.BlockPos position, UUID device,
            @org.jetbrains.annotations.Nullable Instrument instrument) implements CustomPacketPayload {
        private static final Type<Screen> TYPE = new Type<>(ResourceLocation.parse("kuayue:cab_screen"));

        public Screen {
            position = position.immutable();
            Objects.requireNonNull(device);
            if (instrument != null && !device.equals(instrument.id()))
                throw new IllegalArgumentException("Mismatched cab display");
        }

        public Screen(int entity, net.minecraft.core.BlockPos position, Instrument instrument) {
            this(entity, position, instrument.id(), instrument);
        }

        /** Stop rendering this device immediately without sending any further instrument data. */
        Screen closed() {
            return new Screen(entity, position, device, null);
        }

        public Type<Screen> type() {
            return TYPE;
        }
    }

    private static final ModuleService<java.util.function.Consumer<Screen>> screenHandler =
            new ModuleService<>("驾驶台显示");

    /** Client setup installs the read-only world display sink. */
    public static void onScreen(java.util.function.Consumer<Screen> handler) {
        screenHandler.bind(handler);
    }

    public static void register(RegisterPayloadHandlersEvent event) {
        var registrar = event.registrar("16");
        registrar.playToClient(
                Screen.TYPE,
                StreamCodec.of(CabPackets::writeScreen, CabPackets::readScreen),
                (packet, context) -> screenHandler.require().accept(packet));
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
        v.desk.write(b);
        if (v.instruments.size() > 64) throw new IllegalArgumentException("Too many instruments");
        b.writeVarInt(v.instruments.size());
        for (var item : v.instruments) writeInstrument(b, item);
    }

    static void writeScreen(RegistryFriendlyByteBuf b, Screen screen) {
        b.writeVarInt(screen.entity());
        b.writeBlockPos(screen.position());
        b.writeBoolean(screen.instrument() != null);
        if (screen.instrument() != null) writeInstrument(b, screen.instrument());
        else b.writeUUID(screen.device());
    }

    static Screen readScreen(RegistryFriendlyByteBuf b) {
        int entity = b.readVarInt();
        var pos = b.readBlockPos();
        return b.readBoolean() ? new Screen(entity, pos, readInstrument(b))
                : new Screen(entity, pos, b.readUUID(), null);
    }

    private static void writeInstrument(RegistryFriendlyByteBuf b, Instrument item) {
        b.writeUUID(item.id);
        b.writeResourceLocation(item.type);
        b.writeVarInt(item.slot);
        b.writeVarLong(item.epoch);
        b.writeNbt(item.data);
        b.writeEnum(item.status.lamp());
        b.writeUtf(item.status.message(), 256);
        b.writeVarLong(item.status.activityTick());
    }

    private static Instrument readInstrument(RegistryFriendlyByteBuf b) {
        var id = b.readUUID();
        var type = b.readResourceLocation();
        int slot = b.readVarInt();
        if (slot < 0) throw new IllegalArgumentException("Invalid instrument slot");
        long epoch = b.readVarLong();
        var data = Objects.requireNonNull(b.readNbt());
        var status = new DeviceRuntime.Status(
                b.readEnum(DeviceRuntime.Lamp.class), b.readUtf(256), b.readVarLong());
        return new Instrument(id, type, slot, epoch, data, status);
    }

    static Snapshot read(RegistryFriendlyByteBuf b) {
        int menu = b.readVarInt();
        var controls = new Controls(b.readVarInt(), b.readVarInt(), b.readVarInt(), b.readVarInt());
        var circuit = CircuitPanelState.read(b);
        var desk = CabPresentation.read(b);
        int count = b.readVarInt();
        if (count < 0 || count > 64) throw new IllegalArgumentException("Too many instruments");
        var items = new ArrayList<Instrument>();
        var ids = new HashSet<UUID>();
        var slots = new HashSet<Integer>();
        for (int i = 0; i < count; i++) {
            var item = readInstrument(b);
            if (!ids.add(item.id) || !slots.add(item.slot))
                throw new IllegalArgumentException("Invalid instrument identity");
            items.add(item);
        }
        return new Snapshot(menu, new View(controls, circuit, items, desk));
    }
}
