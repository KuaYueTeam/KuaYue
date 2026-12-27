package cn.kycraft.kuayue.driving;

import cn.kycraft.kuayue.spi.ModuleService;

import com.lowdragmc.lowdraglib2.gui.holder.ModularUIContainerMenu;

import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;

import java.util.*;
import java.util.function.Consumer;

public final class EquipmentPackets {
    private static final ModuleService<Consumer<Indicators>> indicatorHandler =
            new ModuleService<>("车载指示灯");

    public static void setIndicatorHandler(Consumer<Indicators> handler) {
        indicatorHandler.bind(handler);
    }

    public record Slot(
            int slot,
            UUID device,
            ResourceLocation type,
            String title,
            DeviceRuntime.Status status,
            String selector,
            boolean fixed) {
        public Slot(
                int slot,
                UUID device,
                ResourceLocation type,
                String title,
                DeviceRuntime.Status status) {
            this(slot, device, type, title, status, "", false);
        }

        public Slot {
            if (slot < 0 || (device == null) != (type == null))
                throw new IllegalArgumentException("Invalid device slot");
            Objects.requireNonNull(title);
            Objects.requireNonNull(status);
        }
    }

    public record State(List<String> rows, List<Slot> slots) {
        public State {
            rows = List.copyOf(rows);
            slots = List.copyOf(slots);
        }

        public static State empty() {
            return new State(List.of("设备连接中"), List.of());
        }
    }

    public record Action(int menu, String action, int slot, UUID expected, long request)
            implements CustomPacketPayload {
        static final Type<Action> TYPE =
                new Type<>(ResourceLocation.parse("kuayue:equipment_action"));

        public Type<Action> type() {
            return TYPE;
        }
    }

    public record View(int menu, State state) implements CustomPacketPayload {
        static final Type<View> TYPE = new Type<>(ResourceLocation.parse("kuayue:equipment_view"));

        public Type<View> type() {
            return TYPE;
        }
    }

    public record Indicator(
            int slot,
            UUID device,
            DeviceRuntime.Lamp lamp,
            boolean card,
            int span,
            String title,
            String selector) {
        public Indicator(int slot, UUID device, DeviceRuntime.Lamp lamp, boolean card) {
            this(slot, device, lamp, card, 1, "", "");
        }

        public Indicator(int slot, UUID device, DeviceRuntime.Lamp lamp) {
            this(slot, device, lamp, false);
        }

        public Indicator {
            if (slot < 0) throw new IllegalArgumentException("Invalid indicator slot");
            Objects.requireNonNull(device);
            Objects.requireNonNull(lamp);
        }
    }

    public record Indicators(
            int entity,
            net.minecraft.core.BlockPos position,
            int capacity,
            List<Indicator> indicators)
            implements CustomPacketPayload {
        static final Type<Indicators> TYPE =
                new Type<>(ResourceLocation.parse("kuayue:equipment_indicators"));

        public Indicators {
            if (entity < -1 || capacity < 1 || capacity > 64)
                throw new IllegalArgumentException("Invalid indicator carrier");
            position = position.immutable();
            indicators = List.copyOf(indicators);
            var slots = new HashSet<Integer>();
            var ids = new HashSet<UUID>();
            for (var indicator : indicators) {
                if (indicator.span() < 1
                        || indicator.span() > capacity
                        || indicator.slot() > capacity - indicator.span()
                        || !ids.add(indicator.device()))
                    throw new IllegalArgumentException("Duplicate or invalid indicator");
                for (int i = 0; i < indicator.span(); i++)
                    if (!slots.add(indicator.slot() + i))
                        throw new IllegalArgumentException("Overlapping equipment");
            }
        }

        public Type<Indicators> type() {
            return TYPE;
        }
    }

    public static void register(RegisterPayloadHandlersEvent event) {
        var registrar = event.registrar("4");
        registrar.playToClient(
                Indicators.TYPE,
                StreamCodec.of(EquipmentPackets::writeIndicators, EquipmentPackets::readIndicators),
                (p, c) -> indicatorHandler.require().accept(p));
        registrar.playToServer(
                Action.TYPE,
                StreamCodec.of(
                        (b, p) -> {
                            b.writeVarInt(p.menu);
                            b.writeUtf(p.action, 64);
                            b.writeVarInt(p.slot);
                            b.writeBoolean(p.expected != null);
                            if (p.expected != null) b.writeUUID(p.expected);
                            b.writeVarLong(p.request);
                        },
                        b ->
                                new Action(
                                        b.readVarInt(),
                                        b.readUtf(64),
                                        b.readVarInt(),
                                        b.readBoolean() ? b.readUUID() : null,
                                        b.readVarLong())),
                (p, c) -> {
                    if (c.player() instanceof ServerPlayer player
                            && player.containerMenu instanceof ModularUIContainerMenu m
                            && m.containerId == p.menu
                            && m.uiHolder instanceof EquipmentMenu menu)
                        menu.action(p.action, p.slot, p.expected, p.request);
                });
        registrar.playToClient(
                View.TYPE,
                StreamCodec.of(EquipmentPackets::write, EquipmentPackets::read),
                (p, c) -> {
                    if (c.player().containerMenu instanceof ModularUIContainerMenu m
                            && m.containerId == p.menu
                            && m.uiHolder instanceof EquipmentMenu menu) menu.view = p.state;
                });
    }

    static void write(RegistryFriendlyByteBuf b, View p) {
        b.writeVarInt(p.menu);
        if (p.state.rows.size() > 32 || p.state.slots.size() > 64)
            throw new IllegalArgumentException("Equipment view size");
        b.writeVarInt(p.state.rows.size());
        p.state.rows.forEach(s -> b.writeUtf(s, 256));
        b.writeVarInt(p.state.slots.size());
        for (var slot : p.state.slots) {
            b.writeVarInt(slot.slot);
            b.writeBoolean(slot.device != null);
            if (slot.device != null) {
                b.writeUUID(slot.device);
                b.writeResourceLocation(slot.type);
            }
            b.writeUtf(slot.title, 256);
            b.writeEnum(slot.status.lamp());
            b.writeUtf(slot.status.message(), 256);
            b.writeVarLong(slot.status.activityTick());
            b.writeUtf(slot.selector, 64);
            b.writeBoolean(slot.fixed);
        }
    }

    static View read(RegistryFriendlyByteBuf b) {
        int menu = b.readVarInt(), count = b.readVarInt();
        if (count < 1 || count > 32) throw new IllegalArgumentException("Equipment rows");
        var rows = new ArrayList<String>();
        for (int i = 0; i < count; i++) rows.add(b.readUtf(256));
        count = b.readVarInt();
        if (count < 0 || count > 64) throw new IllegalArgumentException("Equipment slots");
        var slots = new ArrayList<Slot>();
        var indices = new HashSet<Integer>();
        var ids = new HashSet<UUID>();
        for (int i = 0; i < count; i++) {
            int slot = b.readVarInt();
            boolean occupied = b.readBoolean();
            var id = occupied ? b.readUUID() : null;
            var type = occupied ? b.readResourceLocation() : null;
            if (!indices.add(slot) || (occupied && !ids.add(id)))
                throw new IllegalArgumentException("Duplicate equipment slot");
            slots.add(
                    new Slot(
                            slot,
                            id,
                            type,
                            b.readUtf(256),
                            new DeviceRuntime.Status(
                                    b.readEnum(DeviceRuntime.Lamp.class),
                                    b.readUtf(256),
                                    b.readVarLong()),
                            b.readUtf(64),
                            b.readBoolean()));
        }
        return new View(menu, new State(rows, slots));
    }

    static void writeIndicators(RegistryFriendlyByteBuf b, Indicators p) {
        b.writeVarInt(p.entity());
        b.writeBlockPos(p.position());
        b.writeVarInt(p.capacity());
        b.writeVarInt(p.indicators().size());
        for (var indicator : p.indicators()) {
            b.writeVarInt(indicator.slot());
            b.writeUUID(indicator.device());
            b.writeEnum(indicator.lamp());
            b.writeBoolean(indicator.card());
            b.writeVarInt(indicator.span());
            b.writeUtf(indicator.title(), 256);
            b.writeUtf(indicator.selector(), 64);
        }
    }

    static Indicators readIndicators(RegistryFriendlyByteBuf b) {
        int entity = b.readVarInt();
        var position = b.readBlockPos();
        int capacity = b.readVarInt(), count = b.readVarInt();
        if (count < 0 || count > 64) throw new IllegalArgumentException("Too many indicators");
        var indicators = new ArrayList<Indicator>();
        for (int i = 0; i < count; i++)
            indicators.add(
                    new Indicator(
                            b.readVarInt(),
                            b.readUUID(),
                            b.readEnum(DeviceRuntime.Lamp.class),
                            b.readBoolean(),
                            b.readVarInt(),
                            b.readUtf(256),
                            b.readUtf(64)));
        return new Indicators(entity, position, capacity, indicators);
    }
}
