package cn.kycraft.kuayue.interlocking.signal;

import com.mojang.logging.LogUtils;
import com.mojang.serialization.Codec;
import com.mojang.serialization.DataResult;
import com.mojang.serialization.codecs.RecordCodecBuilder;

import net.minecraft.nbt.*;

import org.slf4j.Logger;

/** The sole persistence/transport boundary for installed signal layouts. */
public final class SignalConfigurationCodec {
    private static final Logger LOGGER = LogUtils.getLogger();
    private static final Codec<SignalConfiguration.Column> COLUMN =
            Codec.STRING.comapFlatMap(
                    s -> {
                        try {
                            return DataResult.success(SignalConfiguration.Column.parse(s));
                        } catch (IllegalArgumentException e) {
                            return DataResult.error(e::getMessage);
                        }
                    },
                    SignalConfiguration.Column::codes);

    private record Raw(
            java.util.List<SignalConfiguration.Column> columns,
            boolean high,
            boolean top,
            int lift,
            int yaw,
            boolean division,
            int indicator) {}

    public static final Codec<SignalConfiguration> CODEC =
            RecordCodecBuilder.<Raw>create(
                            i ->
                                    i.group(
                                                    COLUMN.listOf()
                                                            .fieldOf("Columns")
                                                            .forGetter(Raw::columns),
                                                    Codec.BOOL
                                                            .fieldOf("HighPost")
                                                            .forGetter(Raw::high),
                                                    Codec.BOOL
                                                            .fieldOf("AlignTop")
                                                            .forGetter(Raw::top),
                                                    Codec.INT.fieldOf("Lift").forGetter(Raw::lift),
                                                    Codec.INT.fieldOf("Yaw").forGetter(Raw::yaw),
                                                    Codec.BOOL
                                                            .optionalFieldOf("Division", false)
                                                            .forGetter(Raw::division),
                                                    Codec.INT
                                                            .optionalFieldOf(
                                                                    "RouteIndicator",
                                                                    SignalConfiguration.AUTO)
                                                            .forGetter(Raw::indicator))
                                            .apply(i, Raw::new))
                    .comapFlatMap(
                            r -> {
                                try {
                                    return DataResult.success(
                                            new SignalConfiguration(
                                                    r.columns,
                                                    r.high,
                                                    r.top,
                                                    r.lift,
                                                    r.yaw,
                                                    r.division,
                                                    r.indicator));
                                } catch (IllegalArgumentException e) {
                                    return DataResult.error(e::getMessage);
                                }
                            },
                            c ->
                                    new Raw(
                                            c.columns(),
                                            c.highPost(),
                                            c.alignTop(),
                                            c.lift(),
                                            c.yaw(),
                                            c.division(),
                                            c.indicator()));

    public static CompoundTag write(SignalConfiguration value) {
        return (CompoundTag)
                CODEC.encodeStart(NbtOps.INSTANCE, value)
                        .resultOrPartial(msg -> LOGGER.warn("Failed to encode signal config: {}", msg))
                        .orElseGet(CompoundTag::new);
    }

    public static SignalConfiguration read(CompoundTag tag) {
        return read(tag, SignalConfiguration.Preset.ENTRY.configuration());
    }

    public static SignalConfiguration read(CompoundTag tag, SignalConfiguration fallback) {
        if (tag == null) return fallback;
        return decode(tag).orElse(fallback);
    }

    static java.util.Optional<SignalConfiguration> decode(Tag tag) {
        var result = CODEC.parse(NbtOps.INSTANCE, tag);
        result.error().ifPresent(e -> LOGGER.warn("Invalid signal installation: {}", e.message()));
        return result.result();
    }

    private SignalConfigurationCodec() {}
}
