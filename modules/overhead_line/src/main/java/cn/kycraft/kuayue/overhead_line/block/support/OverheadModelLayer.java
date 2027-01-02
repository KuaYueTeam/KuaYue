package cn.kycraft.kuayue.overhead_line.block.support;

import cn.kycraft.kuayue.overhead_line.block.decorating.OverheadStateModel;
import cn.kycraft.kuayue.overhead_line.block.support.variants.ModelledOverheadSupportBlock;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.block.state.BlockState;
import org.jetbrains.annotations.Nullable;
import org.joml.Matrix4f;

import java.util.List;
import java.util.Objects;

/** One actual rendered model and its model-local to block-local transform. */
public record OverheadModelLayer(ResourceLocation model, Matrix4f transform,
                                 @Nullable OverheadSupportType rigType,
                                 @Nullable OverheadSupportAdjustment adjustment) {
    public OverheadModelLayer {
        Objects.requireNonNull(model, "model");
        transform = new Matrix4f(Objects.requireNonNull(transform, "transform"));
    }

    public OverheadModelLayer(ResourceLocation model, Matrix4f transform) {
        this(model, transform, null, null);
    }

    @Override
    public Matrix4f transform() {
        return new Matrix4f(transform);
    }

    public static List<OverheadModelLayer> forState(BlockState state, OverheadModelPose.Adjustment adjustment) {
        if (state.getBlock() instanceof OverheadStateModel dynamic) {
            return List.copyOf(dynamic.modelLayers(state, adjustment));
        }
        if (state.getBlock() instanceof ModelledOverheadSupportBlock support) {
            var type = OverheadSupportType.find(state);
            if (type != null && type.isComposite()) {
                boolean mirrored = support.mirrored(state);
                var layers = new java.util.ArrayList<OverheadModelLayer>(type.armCount());
                int yaw = support.modelYaw(state);
                for (int arm = 0; arm < type.armCount(); arm++) {
                    var hanger = type.arm(arm);
                    layers.add(new OverheadModelLayer(hanger.rigType().model(),
                            OverheadSupportPose.placement(yaw, OverheadSupportAdjustment.ZERO,
                                    hanger.lateralOffset(), mirrored), hanger.rigType(),
                            OverheadSupportAdjustment.ZERO));
                }
                return List.copyOf(layers);
            }
            return List.of(new OverheadModelLayer(support.model(), support.modelPose(state, adjustment).localTransform()));
        }
        return List.of();
    }

    /** Quarter turns use exact 0/1 coefficients; other angles retain the renderer's float matrix. */
    public static Matrix4f rotateY(Matrix4f matrix, double degrees) {
        if (degrees % 90.0 == 0.0) {
            int quarter = Math.floorMod((int) (degrees % 360.0 / 90.0), 4);
            float sine = switch (quarter) { case 1 -> 1; case 3 -> -1; default -> 0; };
            float cosine = switch (quarter) { case 0 -> 1; case 2 -> -1; default -> 0; };
            return matrix.mul(new Matrix4f().m00(cosine).m02(-sine).m20(sine).m22(cosine));
        }
        return matrix.rotateY((float) Math.toRadians(degrees));
    }
}
