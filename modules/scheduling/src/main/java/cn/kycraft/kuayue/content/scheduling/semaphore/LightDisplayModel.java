package cn.kycraft.kuayue.content.scheduling.semaphore;

import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import lombok.Getter;
import lombok.Setter;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import org.jetbrains.annotations.NotNull;

import java.util.Objects;
import java.util.function.Consumer;

/** Runtime state of one semaphore head. */
public class LightDisplayModel {

    /** Vanilla NBT/JSON codec. */
    public static final Codec<LightDisplayModel> CODEC = RecordCodecBuilder.create(instance -> instance.group(
            LightType.CODEC.fieldOf("type").forGetter(LightDisplayModel::getType),
            Codec.BOOL.fieldOf("flashing").forGetter(LightDisplayModel::isFlashing),
            Codec.INT.fieldOf("cycleTime").forGetter(LightDisplayModel::getCycleTime)
    ).apply(instance, LightDisplayModel::new));

    /** Network codec; the payload reuses the NBT form of {@link #CODEC}. */
    public static final StreamCodec<io.netty.buffer.ByteBuf, LightDisplayModel> STREAM_CODEC =
            ByteBufCodecs.fromCodec(CODEC);

    @Getter
    @NotNull
    private LightType type;

    @Getter
    private LightType currentLightType;

    @Getter
    @Setter
    private boolean flashing;

    @Getter
    private int cycleTime;


    private int tick;

    @Getter
    private boolean dirty = false;

    public LightDisplayModel(@NotNull LightType type) {
        this.type = type;
        this.currentLightType = type;
        this.flashing = false;
        this.cycleTime = 20;
        this.tick = 0;
    }

    public LightDisplayModel(@NotNull LightType type, boolean flashing, int cycleTime) {
        this.type = type;
        this.currentLightType = type;
        this.flashing = flashing;
        this.cycleTime = cycleTime;
        this.tick = 0;
    }

    public LightDisplayModel() {
        this(LightType.OFF);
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

    public void setCycleTime(int cycleTime) {
        this.cycleTime = cycleTime;
        this.tick = 0;
    }

    public void resetTick() {
        this.tick = 0;
    }

    public void tick() {
        if (!flashing || type == LightType.OFF) return;
        if (tick >= cycleTime) {
            tick = 0;
            currentLightType = currentLightType == type ? LightType.OFF : type;
            dirty = true;
        } else {
            tick++;
            dirty = false;
        }
    }

    @Override
    public int hashCode() {
        return Objects.hash(type, flashing, cycleTime);
    }
}
