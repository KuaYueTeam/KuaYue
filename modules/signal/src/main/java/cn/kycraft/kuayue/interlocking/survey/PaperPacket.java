package cn.kycraft.kuayue.interlocking.survey;

import com.lowdragmc.lowdraglib2.gui.holder.ModularUIContainerMenu;

import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;

public record PaperPacket(int menu, String action, String argument) implements CustomPacketPayload {
    private static final Type<PaperPacket> TYPE =
            new Type<>(ResourceLocation.parse("kuayue:paper_action"));

    @Override
    public Type<PaperPacket> type() {
        return TYPE;
    }

    public static void register(RegisterPayloadHandlersEvent event) {
        StreamCodec<RegistryFriendlyByteBuf, PaperPacket> codec =
                StreamCodec.of(
                        (b, p) -> {
                            b.writeVarInt(p.menu);
                            b.writeUtf(p.action, 24);
                            b.writeUtf(p.argument, 1200);
                        },
                        b -> new PaperPacket(b.readVarInt(), b.readUtf(24), b.readUtf(1200)));
        event.registrar("1")
                .playToServer(
                        TYPE,
                        codec,
                        (p, c) -> {
                            if (c.player() instanceof ServerPlayer player
                                    && player.containerMenu instanceof ModularUIContainerMenu m
                                    && m.containerId == p.menu
                                    && m.uiHolder instanceof PaperMenu paper
                                    && paper.isStillValid(player))
                                paper.action(player, p.action, p.argument);
                        });
    }
}
