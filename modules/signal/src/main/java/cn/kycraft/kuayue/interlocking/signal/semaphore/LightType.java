package cn.kycraft.kuayue.interlocking.signal.semaphore;

import com.mojang.serialization.Codec;
import net.minecraft.util.StringRepresentable;
import org.jetbrains.annotations.NotNull;

/** The colour shown by one semaphore head; {@code OFF} is a dark lamp with no light. */
public enum LightType implements StringRepresentable {
    WHITE(0xffffffff, "white"),
    RED(0xffff0000, "red"),
    GREEN(0xff00ff00, "green"),
    YELLOW(0xffffff00, "yellow"),
    BLUE(0xff0000ff, "blue"),
    PURPLE(0xffbe62ff, "purple"),
    OFF(0x00000000, "off");

    /** Vanilla NBT/JSON codec keyed by {@link #getSerializedName()}. */
    public static final Codec<LightType> CODEC = StringRepresentable.fromEnum(LightType::values);

    /** Standard 0xAARRGGBB colour, for UI tinting and future palette lookups. */
    public final int color;
    public final String name;

    private LightType(int color, String name) {
        this.color = color;
        this.name = name;
    }

    @Override
    public @NotNull String getSerializedName() {
        return name;
    }

    public static boolean isOn(LightType type) {
        return type != OFF;
    }
}
