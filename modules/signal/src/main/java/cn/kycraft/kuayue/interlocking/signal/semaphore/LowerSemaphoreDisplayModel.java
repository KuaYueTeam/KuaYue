package cn.kycraft.kuayue.interlocking.signal.semaphore;

import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.neoforge.event.tick.LevelTickEvent;
import org.jetbrains.annotations.NotNull;

import java.util.ArrayList;
import java.util.List;

/**
 * Display state of the whole lower semaphore: pole layout, per-head light states and the overall
 * yaw. Its codec unifies every nested display model ({@link LightDisplayModel}, and together with
 * the sibling {@link CtrlboxDisplayModel} covers the entire assembly).
 */
public class LowerSemaphoreDisplayModel {

    /** Vanilla NBT/JSON codec; pole lists carry only the mounted heads, counts derive from them. */
    public static final Codec<LowerSemaphoreDisplayModel> CODEC = RecordCodecBuilder.create(instance -> instance.group(
            Codec.BOOL.fieldOf("dual").forGetter(LowerSemaphoreDisplayModel::isDual),
            Codec.BOOL.fieldOf("align_head").forGetter(LowerSemaphoreDisplayModel::isAlignHead),
            Codec.INT.fieldOf("max_light_count").forGetter(LowerSemaphoreDisplayModel::getMaxLightCount),
            Codec.INT.fieldOf("y_offset").forGetter(LowerSemaphoreDisplayModel::getYOffset),
            Codec.STRING.fieldOf("sign_text").forGetter(LowerSemaphoreDisplayModel::getSignText),
            LightDisplayModel.CODEC.listOf().fieldOf("left_pole").forGetter(model -> poleList(model, true)),
            LightDisplayModel.CODEC.listOf().fieldOf("right_pole").forGetter(model -> poleList(model, false)),
            Codec.INT.fieldOf("yaw").forGetter(LowerSemaphoreDisplayModel::getYaw)
    ).apply(instance, LowerSemaphoreDisplayModel::new));

    /** Network codec; the payload reuses the NBT form of {@link #CODEC}. */
    public static final StreamCodec<io.netty.buffer.ByteBuf, LowerSemaphoreDisplayModel> STREAM_CODEC =
            ByteBufCodecs.fromCodec(CODEC);

    private boolean dual;
    public boolean isDual() { return dual; }

    private boolean alignHead;
    public boolean isAlignHead() { return alignHead; }
    public void setAlignHead(boolean value) { alignHead = value; }

    private final int maxLightCount;
    public int getMaxLightCount() { return maxLightCount; }

    @NotNull
    private String signText = "";
    public String getSignText() { return signText; }
    public void setSignText(String value) { signText = value; }

    private final LightDisplayModel[] leftPole;
    private final LightDisplayModel[] rightPole;

    private int leftCount, yOffset;
    public int getLeftCount() { return leftCount; }
    public int getYOffset() { return yOffset; }
    private int rightCount;

    /** Yaw of the whole semaphore (base, poles, heads and control boxes), degrees 0-359; 0 = facing +Z. */
    private int yaw;
    public int getYaw() { return yaw; }

    public static LowerSemaphoreDisplayModel single(int maxLightCount, int currentLightCount) {
        LowerSemaphoreDisplayModel model = new LowerSemaphoreDisplayModel(false, maxLightCount);
        model.setLeftLightCount(currentLightCount);
        return model;
    }

    public static LowerSemaphoreDisplayModel dual(int maxLightCount, int leftLightCount, int rightLightCount) {
        LowerSemaphoreDisplayModel model = new LowerSemaphoreDisplayModel(true, maxLightCount);
        model.setLeftLightCount(leftLightCount);
        model.setRightLightCount(rightLightCount);
        return model;
    }

    public LowerSemaphoreDisplayModel(boolean dual, int maxLightCount) {
        this.dual = dual;
        this.maxLightCount = maxLightCount;
        this.leftPole = new LightDisplayModel[maxLightCount];
        this.rightPole = new LightDisplayModel[maxLightCount];
        leftCount = 0;
        rightCount = 0;
        yaw = 0;
        yOffset = 0;
        alignHead = false;
    }

    /** Codec-facing constructor: rebuilds the poles from the serialized head lists. */
    public LowerSemaphoreDisplayModel(boolean dual,
                                      boolean alignHead,
                                      int maxLightCount,
                                      int yOffset,
                                      String signText,
                                      List<LightDisplayModel> leftPole,
                                      List<LightDisplayModel> rightPole,
                                      int yaw) {
        this(dual, maxLightCount);
        this.alignHead = alignHead;
        this.yOffset = yOffset;
        this.signText = signText;
        setLeftLightCount(leftPole.size());
        if (dual) setRightLightCount(rightPole.size());
        for (int i = 0; i < leftPole.size(); i++) {
            LightDisplayModel light = leftPole.get(i);
            this.leftPole[i] = new LightDisplayModel(light.getType(), light.isFlashing(), light.getCycleTime());
        }
        if (dual) {
            for (int i = 0; i < rightPole.size(); i++) {
                LightDisplayModel light = rightPole.get(i);
                this.rightPole[i] = new LightDisplayModel(light.getType(), light.isFlashing(), light.getCycleTime());
            }
        }
        this.yaw = Math.floorMod(yaw, 360);
    }

    private static List<LightDisplayModel> poleList(LowerSemaphoreDisplayModel model, boolean leftOrRight) {
        List<LightDisplayModel> result = new ArrayList<>();
        int count = leftOrRight ? model.leftCount : model.rightCount;
        for (int i = 0; i < count; i++) {
            LightDisplayModel light = model.getLight(i, leftOrRight);
            if (light != null) result.add(light);
        }
        return result;
    }

    public void setLightCount(int count, boolean leftOrRight) {
        if (!dual) leftOrRight = true;
        int currentCount = leftOrRight ? leftCount : rightCount;
        LightDisplayModel[] pole = leftOrRight ? leftPole : rightPole;
        if (count < 0 || count > maxLightCount || currentCount == count) {
            return;
        }
        if (currentCount < count) {
            for (int i = currentCount; i < count; i++) {
                pole[i] = new LightDisplayModel(LightType.OFF);
            }
        }
        else {
            for (int i = count; i < currentCount; i++) {
                pole[i] = null;
            }
        }
        if (leftOrRight) {leftCount = count;}
        else rightCount = count;
    }

    public void setLeftLightCount(int count) {
        setLightCount(count, true);
    }

    /**
     * Switches between one and two poles at runtime; the left pole and its lights are kept. The
     * newly added pole starts with one OFF head so it is visible immediately.
     */
    public void setDual(boolean dual) {
        if (this.dual == dual) return;
        this.dual = dual;
        rightCount = 0;
        if (dual) setRightLightCount(1);
    }

    public void setRightLightCount(int count) {
        setLightCount(count, false);
    }

    public void setYaw(int yaw) {
        this.yaw = Math.floorMod(yaw, 360);
    }

    /** Extra lift of the poles and lights, in pixels; negative values are clamped to 0. */
    public void setYOffset(int yOffset) {
        this.yOffset = Math.max(0, yOffset);
    }

    public int getRightCount() {
        if (!dual) return leftCount;
        return rightCount;
    }

    /** The light on one pole, or null when the index is outside the current count. */
    public LightDisplayModel getLight(int index, boolean leftOrRight) {
        if (!dual) leftOrRight = true;
        LightDisplayModel[] pole = leftOrRight ? leftPole : rightPole;
        int count = leftOrRight ? leftCount : rightCount;
        return index >= 0 && index < count ? pole[index] : null;
    }

    /**
     * Global number of a head, 0-based bottom-up: the left pole counts 0..leftCount-1 and the
     * right pole continues at {@code leftCount}. A single pole is the left slot, so it starts at 0.
     */
    public int lightNumber(int index, boolean leftOrRight) {
        return leftOrRight ? index : leftCount + index;
    }

    public void tick() {
        for (int i = 0; i < leftCount; i++) {
            if (leftPole[i] != null) {
                leftPole[i].tick();
            }
        }
        if (!dual) return;
        for (int i = 0; i < rightCount; i++) {
            if (rightPole[i] != null) {
                rightPole[i].tick();
            }
        }
    }

    public void resetAllLights() {
        for (int i = 0; i < leftCount; i++) {
            if (leftPole[i] != null) {
                leftPole[i].resetTick();
            }
        }
        if (!dual) return;
        for (int i = 0; i < rightCount; i++) {
            if (rightPole[i] != null) {
                rightPole[i].resetTick();
            }
        }
    }

    public LightDisplayModel[] getLights() {
        LightDisplayModel[] result = new LightDisplayModel[leftCount + (dual ? rightCount : 0)];
        for (int i = 0; i < leftCount; i++) {
            if (leftPole[i] != null) {
                result[i] = leftPole[i];
            }
        }
        if (!dual) return result;
        for (int i = 0; i < rightCount; i++) {
            if (rightPole[i] != null) {
                result[i + leftCount] = rightPole[i];
            }
        }
        return result;
    }

    public void collectDirty(List<LightDisplayModel> models) {
        if (!models.isEmpty()) models.clear();
        for (int i = 0; i < leftCount; i++) {
            if (leftPole[i] != null) {
                models.add(leftPole[i]);
            }
        }
        if (!dual) return;
        for (int i = 0; i < rightCount; i++) {
            if (rightPole[i] != null) {
                models.add(rightPole[i]);
            }
        }
    }

    @SubscribeEvent
    public void tick(LevelTickEvent event) {
        tick();
    }
}
