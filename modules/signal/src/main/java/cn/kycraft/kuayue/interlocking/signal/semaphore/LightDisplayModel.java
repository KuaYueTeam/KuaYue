package cn.kycraft.kuayue.interlocking.signal.semaphore;

import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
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

    @NotNull
    private LightType type;
    public LightType getType() { return type; }

    private LightType currentLightType;
    public LightType getCurrentLightType() { return currentLightType; }

    private boolean flashing;
    public boolean isFlashing() { return flashing; }
    public void setFlashing(boolean value) { flashing = value; }

    private int cycleTime;
    public int getCycleTime() { return cycleTime; }


    private int tick;

    private boolean dirty = false;
    public boolean isDirty() { return dirty; }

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
