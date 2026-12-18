package cn.kycraft.kuayue.interlocking.signal;

import com.lowdragmc.lowdraglib2.gui.holder.ModularUIContainerMenu;

import net.minecraft.network.codec.*;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;

public final class SignalConfigurationPackets {
    public record Save(int menu, SignalConfiguration configuration) implements CustomPacketPayload {
        static final Type<Save> TYPE =
                new Type<>(ResourceLocation.parse("kuayue:signal_config_save"));

        public Type<Save> type() {
            return TYPE;
        }
    }

    public record View(
            int menu,
            SignalConfiguration configuration,
            SignalConfiguration.Preset preset,
            int indicatorMask,
            String message)
            implements CustomPacketPayload {
        static final Type<View> TYPE =
                new Type<>(ResourceLocation.parse("kuayue:signal_config_view"));

        public Type<View> type() {
            return TYPE;
        }
    }

    public static void register(RegisterPayloadHandlersEvent e) {
        var r = e.registrar("1");
        var config = ByteBufCodecs.fromCodec(SignalConfigurationCodec.CODEC);
        r.playToServer(
                Save.TYPE,
                StreamCodec.composite(
                        ByteBufCodecs.VAR_INT, Save::menu, config, Save::configuration, Save::new),
                (p, c) -> {
                    if (c.player().containerMenu instanceof ModularUIContainerMenu m
                            && m.containerId == p.menu
                            && m.uiHolder instanceof SignalConfigurationMenu h)
                        h.save(p.configuration);
                });
        r.playToClient(
                View.TYPE,
                StreamCodec.of(
                        (b, p) -> {
                            b.writeVarInt(p.menu);
                            config.encode(b, p.configuration);
                            b.writeEnum(p.preset);
                            b.writeByte(p.indicatorMask);
                            b.writeUtf(p.message, 128);
                        },
                        b ->
                                new View(
                                        b.readVarInt(),
                                        config.decode(b),
                                        b.readEnum(SignalConfiguration.Preset.class),
                                        b.readUnsignedByte(),
                                        b.readUtf(128))),
                (p, c) -> {
                    if (c.player().containerMenu instanceof ModularUIContainerMenu m
                            && m.containerId == p.menu
                            && m.uiHolder instanceof SignalConfigurationMenu h) {
                        h.configuration = p.configuration;
                        h.preset = p.preset;
                        h.indicatorMask = p.indicatorMask;
                        h.message = p.message;
                    }
                });
    }
}
