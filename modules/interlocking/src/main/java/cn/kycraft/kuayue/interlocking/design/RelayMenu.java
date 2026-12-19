package cn.kycraft.kuayue.interlocking.design;

import com.lowdragmc.lowdraglib2.gui.factory.PlayerUIMenuType;
import com.lowdragmc.lowdraglib2.gui.holder.ModularUIContainerMenu;
import com.lowdragmc.lowdraglib2.gui.ui.*;

import cn.kycraft.lattice.core.saved.ExternalNbtView;

import net.minecraft.nbt.*;
import net.minecraft.network.chat.Component;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.player.Player;
import net.neoforged.neoforge.network.PacketDistributor;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;

import java.util.*;

final class RelayMenu implements PlayerUIMenuType.PlayerUIHolder {
    static final ResourceLocation ID = RelayEquipment.id("relay_drawing");
    static final UUID KEY = new UUID(0, 23);
    static final ExternalNbtView<CompoundTag> VIEW = new ExternalNbtView<>(ID, (t, r) -> t);
    private RelayPlant plant;
    private String type;
    private UUID frame;

    RelayMenu(Player p) {
        if (p.level().isClientSide) VIEW.clear();
    }

    static void open(ServerPlayer p, UUID id, String type, UUID frame) {
        var plant = RelayWorld.get(p.serverLevel()).plants.get(id);
        if (plant == null) {
            RelayEquipment.tell(p, "当前世界没有这份图纸");
            return;
        }
        var menu = new RelayMenu(p);
        menu.plant = plant;
        menu.type = type;
        menu.frame = frame;
        p.openMenu(
                new net.minecraft.world.SimpleMenuProvider(
                        (i, inv, pl) ->
                                new ModularUIContainerMenu(
                                        com.lowdragmc.lowdraglib2.gui.factory.LDMenuTypes.PLAYER_UI
                                                .get(),
                                        i,
                                        inv,
                                        menu),
                        Component.literal("6502 电气集中联锁")),
                buf -> buf.writeResourceLocation(ID));
    }

    @Override
    public boolean isStillValid(Player p) {
        if (frame == null) return p.isAlive();
        var u = plant.units.get(frame);
        return u != null
                && p.level().dimension().location().toString().equals(plant.dimension)
                && p.distanceToSqr(u.origin().getCenter()) < 100;
    }

    @Override
    public ModularUI createUI(Player p) {
        return cn.kycraft.kuayue.spi.ui.ClientUiHooks.create(
                this, p, () -> ModularUI.of(UI.of(new UIElement(), List.of(), size -> size), p));
    }

    record Action(int menu, String key) implements CustomPacketPayload {
        static final Type<Action> TYPE = new Type<>(ID);

        public Type<Action> type() {
            return TYPE;
        }
    }

    static void request(Player p, String key) {
        PacketDistributor.sendToServer(new Action(p.containerMenu.containerId, key));
    }

    static void register(RegisterPayloadHandlersEvent e) {
        e.registrar("1")
                .playToServer(
                        Action.TYPE,
                        StreamCodec.of(
                                (b, r) -> {
                                    b.writeVarInt(r.menu);
                                    b.writeUtf(r.key, 96);
                                },
                                b -> new Action(b.readVarInt(), b.readUtf(96))),
                        (r, c) ->
                                c.enqueueWork(
                                        () -> {
                                            if (c.player() instanceof ServerPlayer p
                                                    && p.containerMenu
                                                            instanceof ModularUIContainerMenu m
                                                    && m.containerId == r.menu
                                                    && m.uiHolder instanceof RelayMenu h
                                                    && h.isStillValid(p)) h.handle(p, r);
                                        }));
    }

    void handle(ServerPlayer p, Action a) {
        var reply = new CompoundTag();
        if (a.key.isEmpty()) {
            reply.put("Design", plant.plan.source());
            reply.put("Definition", RelayPlanCodec.encode(plant.plan));
            reply.putString("Name", plant.name);
            reply.putString("Mode", type);
        } else if (frame != null && !a.key.equals("?")) {
            String key = a.key.substring(1);
            if (!plant.plan.terminals.contains(key)) return;
            var world = RelayWorld.get(p.serverLevel());
            if (a.key.startsWith("-") && frame.equals(plant.bindings.get(key))) plant.unbind(key);
            else if (a.key.startsWith("+") && !plant.bindings.containsKey(key)) {
                boolean used =
                        world.plants.values().stream()
                                .anyMatch(other -> other.bindings.containsKey(key));
                if (!used) {
                    var index = new RelayField.Index(plant.dimension);
                    UUID physical = plant.field.resolvePhysicalId(key, index);
                    if (physical != null) {
                        for (var other : world.plants.values()) {
                            if (other == plant) continue;
                            for (var otherKey : other.bindings.keySet()) {
                                if (physical.equals(other.field.resolvePhysicalId(otherKey, index))) {
                                    used = true;
                                    break;
                                }
                            }
                            if (used) break;
                        }
                    }
                }
                if (!used) plant.bind(plant.units.get(frame), key);
                else reply.putString("Error", "该室外设备已绑定其他分线盘");
            }
            world.setDirty();
        }
        if (plant.field.rescan && !plant.bindings.isEmpty())
            plant.field.rebind(new RelayField.Index(plant.dimension));
        var status = new CompoundTag();
        plant.bindings.forEach(
                (k, v) ->
                        status.putInt(
                                k,
                                (plant.field.missing.contains(k) ? -1 : 1)
                                        * (v.equals(frame) ? 1 : 2)));
        reply.put("Status", status);
        reply.putLongArray("Installed", plant.sim.installed.toLongArray());
        reply.putLongArray("Up", plant.sim.up.toLongArray());
        if (!plant.sim.fault.isEmpty()) reply.putString("Error", plant.sim.fault);
        VIEW.send(p, a.menu, KEY, reply);
    }
}
