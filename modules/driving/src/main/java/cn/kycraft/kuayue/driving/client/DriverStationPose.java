package cn.kycraft.kuayue.driving.client;

import com.simibubi.create.content.contraptions.render.ContraptionMatrices;

import net.minecraft.core.Direction;

import org.joml.Matrix4f;

/** Shared model origin for the driving desk, its mounted instruments and the two driver seats. */
final class DriverStationPose {
    private DriverStationPose() {}

    static Matrix4f local(Direction facing, int inset) {
        // NeoKuaYue's AnimModel supplied the last (+.5, 0, +.5) internally.
        return new Matrix4f()
                .translation(.5f, 0, .5f)
                // Local +Z is forward. The block faces the driver, and MC yaw is
                // clockwise while a positive JOML rotation around Y is counterclockwise.
                .rotateY((float) Math.toRadians(-facing.getOpposite().toYRot()))
                .translate(0, 0, -inset / 16f);
    }

    static Matrix4f actor(ContraptionMatrices matrices) {
        // Create's renderActors pushes the block position onto getModel() before this callback.
        // getModelViewProjection(), used by the vanilla card slot, is still carriage-relative.
        return new Matrix4f(matrices.getWorld()).mul(matrices.getModel().last().pose());
    }
}
