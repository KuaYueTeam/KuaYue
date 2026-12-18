package cn.kycraft.kuayue.driving;

import com.lowdragmc.lowdraglib2.gui.holder.ModularUIContainerMenu;

import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;

import java.util.*;

public final class EquipmentPackets {
    public record Action(int menu, String action, long request) implements CustomPacketPayload {
        static final Type<Action> TYPE =
                new Type<>(ResourceLocation.parse("kuayue:equipment_action"));

        public Type<Action> type() {
            return TYPE;
        }
    }

    public record View(int menu, List<String> rows) implements CustomPacketPayload {
        static final Type<View> TYPE = new Type<>(ResourceLocation.parse("kuayue:equipment_view"));

        public Type<View> type() {
            return TYPE;
        }
    }

    public static void register(RegisterPayloadHandlersEvent e) {
        var r = e.registrar("1");
        r.playToServer(
                Action.TYPE,
                StreamCodec.of(
                        (b, p) -> {
                            b.writeVarInt(p.menu);
                            b.writeUtf(p.action, 64);
                            b.writeVarLong(p.request);
                        },
                        b -> new Action(b.readVarInt(), b.readUtf(64), b.readVarLong())),
                (p, c) -> {
                    if (c.player() instanceof ServerPlayer player
                            && player.containerMenu instanceof ModularUIContainerMenu m
                            && m.containerId == p.menu
                            && m.uiHolder instanceof EquipmentMenu menu)
                        menu.action(p.action, p.request);
                });
        r.playToClient(
                View.TYPE,
                StreamCodec.of(
                        (b, p) -> {
                            b.writeVarInt(p.menu);
                            b.writeVarInt(p.rows.size());
                            p.rows.forEach(s -> b.writeUtf(s, 256));
                        },
                        b -> {
                            int menu = b.readVarInt(), count = b.readVarInt();
                            if (count < 0 || count > 32) throw new IllegalArgumentException();
                            var rows = new ArrayList<String>();
                            for (int i = 0; i < count; i++) rows.add(b.readUtf(256));
                            return new View(menu, List.copyOf(rows));
                        }),
                (p, c) -> {
                    if (c.player().containerMenu instanceof ModularUIContainerMenu m
                            && m.containerId == p.menu
                            && m.uiHolder instanceof EquipmentMenu menu) menu.view = p.rows;
                });
    }
}
