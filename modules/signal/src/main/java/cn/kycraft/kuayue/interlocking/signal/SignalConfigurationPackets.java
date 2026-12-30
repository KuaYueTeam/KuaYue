package cn.kycraft.kuayue.interlocking.signal;

import cn.kycraft.kuayue.spi.ModuleService;

import com.lowdragmc.lowdraglib2.gui.holder.ModularUIContainerMenu;

import net.minecraft.core.BlockPos;
import net.minecraft.network.codec.*;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.function.BiConsumer;

public final class SignalConfigurationPackets {
    private static final ModuleService<BiConsumer<BlockPos, Map<String, Integer>>> levelsHandler =
            new ModuleService<>("信号灯反馈");

    public static void setLevelsHandler(BiConsumer<BlockPos, Map<String, Integer>> handler) {
        levelsHandler.bind(handler);
    }

    public record Save(int menu, SignalConfiguration configuration, String number)
            implements CustomPacketPayload {
        public Save(int menu, SignalConfiguration configuration) {
            this(menu, configuration, "");
        }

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
            String number,
            String message)
            implements CustomPacketPayload {
        static final Type<View> TYPE =
                new Type<>(ResourceLocation.parse("kuayue:signal_config_view"));

        public Type<View> type() {
            return TYPE;
        }
    }

    public record Levels(BlockPos pos, Map<String, Integer> levels) implements CustomPacketPayload {
        static final Type<Levels> TYPE =
                new Type<>(ResourceLocation.parse("kuayue:signal_levels"));

        public Levels {
            pos = pos.immutable();
            levels = Map.copyOf(levels);
        }

        public Type<Levels> type() {
            return TYPE;
        }
    }

    public static void register(RegisterPayloadHandlersEvent e) {
        var r = e.registrar("1");
        var config = ByteBufCodecs.fromCodec(SignalConfigurationCodec.CODEC);
        r.playToServer(
                Save.TYPE,
                StreamCodec.of(
                        (b, p) -> {
                            b.writeVarInt(p.menu);
                            config.encode(b, p.configuration);
                            b.writeUtf(p.number == null ? "" : p.number, 32);
                        },
                        b -> new Save(b.readVarInt(), config.decode(b), b.readUtf(32))),
                (p, c) -> {
                    if (c.player().containerMenu instanceof ModularUIContainerMenu m
                            && m.containerId == p.menu
                            && m.uiHolder instanceof SignalConfigurationMenu h)
                        h.save(p.configuration, p.number);
                });
        r.playToClient(
                View.TYPE,
                StreamCodec.of(
                        (b, p) -> {
                            b.writeVarInt(p.menu);
                            config.encode(b, p.configuration);
                            b.writeEnum(p.preset);
                            b.writeByte(p.indicatorMask);
                            b.writeUtf(p.number == null ? "" : p.number, 32);
                            b.writeUtf(p.message, 128);
                        },
                        b ->
                                new View(
                                        b.readVarInt(),
                                        config.decode(b),
                                        b.readEnum(SignalConfiguration.Preset.class),
                                        b.readUnsignedByte(),
                                        b.readUtf(32),
                                        b.readUtf(128))),
                (p, c) -> {
                    if (c.player().containerMenu instanceof ModularUIContainerMenu m
                            && m.containerId == p.menu
                            && m.uiHolder instanceof SignalConfigurationMenu h) {
                        h.configuration = p.configuration;
                        h.preset = p.preset;
                        h.indicatorMask = p.indicatorMask;
                        h.number = p.number;
                        h.message = p.message;
                    }
                });
        r.playToClient(
                Levels.TYPE,
                StreamCodec.of(
                        (b, p) -> {
                            b.writeBlockPos(p.pos);
                            int count = Math.min(p.levels.size(), 64);
                            b.writeVarInt(count);
                            int written = 0;
                            for (var entry : p.levels.entrySet()) {
                                if (written++ >= count) break;
                                b.writeUtf(entry.getKey(), 32);
                                b.writeVarInt(entry.getValue());
                            }
                        },
                        b -> {
                            BlockPos pos = b.readBlockPos();
                            int count = b.readVarInt();
                            if (count < 0 || count > 64)
                                throw new IllegalArgumentException(
                                        "Invalid signal level count: " + count);
                            Map<String, Integer> map = new LinkedHashMap<>();
                            for (int i = 0; i < count; i++)
                                map.put(b.readUtf(32), b.readVarInt());
                            return new Levels(pos, map);
                        }),
                (p, c) -> c.enqueueWork(() -> levelsHandler.require().accept(p.pos, p.levels)));
    }
}
