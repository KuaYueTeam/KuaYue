package cn.kycraft.kuayue.interlocking.signal;

import com.mojang.serialization.Codec;
import com.mojang.serialization.DataResult;
import com.mojang.serialization.codecs.RecordCodecBuilder;

import net.minecraft.nbt.*;

/** The sole persistence/transport boundary for installed signal layouts. */
public final class SignalConfigurationCodec {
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
        return (CompoundTag) CODEC.encodeStart(NbtOps.INSTANCE, value).getOrThrow();
    }

    public static SignalConfiguration read(CompoundTag tag) {
        return CODEC.parse(NbtOps.INSTANCE, tag).getOrThrow();
    }

    private SignalConfigurationCodec() {}
}
