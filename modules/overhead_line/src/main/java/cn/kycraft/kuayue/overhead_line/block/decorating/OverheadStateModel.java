package cn.kycraft.kuayue.overhead_line.block.decorating;

import cn.kycraft.kuayue.overhead_line.block.support.OverheadModelPose;
import cn.kycraft.kuayue.overhead_line.block.support.OverheadModelLayer;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.block.state.BlockState;
import org.joml.Matrix4f;

import java.util.List;

/**
 * A block whose world model is chosen from its block state.
 *
 * <p>The renderer draws these blocks through an {@code OverheadModelBlockEntity}, so a state change
 * also switches the model instance. The transform works directly in block space (0..1 per axis, Y
 * up) and therefore follows the same convention as vanilla block state rotations.</p>
 */
public interface OverheadStateModel {
    /** The KasugaLib model id for the given state, including the {@code models/} prefix and suffix. */
    ResourceLocation modelFor(BlockState state);

    /**
     * All model layers drawn for the given state. Most states use a single model; the two legacy
     * pillar bases were modelled with two textures, which the Java model pipeline cannot express,
     * so they are split into a body layer and a base layer drawn at the same position.
     */
    default List<ResourceLocation> modelsFor(BlockState state) {
        return List.of(modelFor(state));
    }

    /** Model layers and transforms drawn for the current block state. */
    default List<OverheadModelLayer> modelLayers(BlockState state, OverheadModelPose.Adjustment adjustment) {
        Matrix4f transform = modelTransform(state, adjustment);
        return modelsFor(state).stream().map(model -> new OverheadModelLayer(model, transform)).toList();
    }

    /** Transform from block space into block-local world space, including the model adjustment. */
    Matrix4f modelTransform(BlockState state, OverheadModelPose.Adjustment adjustment);

    /**
     * Vanilla-compatible block-space transform: {@code T(0.5) * Ry(-yaw) * Rx(-x) * T(-0.5)} with
     * {@code x = 180} when {@code flipVertically} is set. This is what {@code BlockModelRotation}
     * and {@code FaceBakery} apply for block state {@code y}/{@code x} rotations, so a model that
     * renders correctly as a vanilla block model also renders correctly here.
     */
    static Matrix4f blockTransform(int yawDegrees, boolean flipVertically,
                                   OverheadModelPose.Adjustment adjustment) {
        Matrix4f matrix = OverheadModelLayer.rotateY(new Matrix4f()
                .translation(0.5f, 0.5f, 0.5f), -((double) yawDegrees + adjustment.yawDegrees()));
        if (flipVertically) {
            matrix.mul(new Matrix4f().m11(-1).m22(-1));
        }
        return matrix
                // 与 OverheadModelPose 一致：先缩放模型空间，再平移、旋转。
                .translate((float) adjustment.translation().x, (float) adjustment.translation().y,
                        (float) adjustment.translation().z)
                .scale((float) adjustment.scale().x, (float) adjustment.scale().y,
                        (float) adjustment.scale().z)
                .translate(-0.5f, -0.5f, -0.5f);
    }
}
