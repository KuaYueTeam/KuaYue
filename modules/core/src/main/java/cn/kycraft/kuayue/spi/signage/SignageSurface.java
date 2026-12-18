package cn.kycraft.kuayue.spi.signage;

import net.minecraft.core.Direction;

import java.util.Objects;

/**
 * Describes a physical surface on a host block where signage can be rendered.
 */
public record SignageSurface(String id, Direction facing, float zOffset) {

    public static final String EXTERIOR = "exterior";
    public static final float DEFAULT_PANEL_Z_OFFSET = -0.432f;

    public SignageSurface {
        Objects.requireNonNull(id, "id");
        Objects.requireNonNull(facing, "facing");
    }

    public static SignageSurface exterior(Direction facing) {
        return new SignageSurface(EXTERIOR, facing, DEFAULT_PANEL_Z_OFFSET);
    }
}
