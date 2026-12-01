package cn.kycraft.kuayue.content.scheduling.semaphore;

import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import lombok.Getter;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import org.jetbrains.annotations.NotNull;

/** Runtime state of one semaphore head. */
public class LightDisplayModel {

    /** Vanilla NBT/JSON codec. */
    public static final Codec<LightDisplayModel> CODEC = RecordCodecBuilder.create(instance -> instance.group(
            LightType.CODEC.fieldOf("type").forGetter(LightDisplayModel::getType)
    ).apply(instance, LightDisplayModel::new));

    /** Network codec; the payload reuses the NBT form of {@link #CODEC}. */
    public static final StreamCodec<io.netty.buffer.ByteBuf, LightDisplayModel> STREAM_CODEC =
            ByteBufCodecs.fromCodec(CODEC);

    @Getter
    @NotNull
    private LightType type;

    public LightDisplayModel(@NotNull LightType type) {
        this.type = type;
    }

    public LightDisplayModel() {
        this.type = LightType.OFF;
    }

    public int getColor() {
        return type.color;
    }

    public boolean isOn() {
        return LightType.isOn(type);
    }

    public void setType(@NotNull LightType type) {
        this.type = type;
    }

}
