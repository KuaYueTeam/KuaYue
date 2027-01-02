package cn.kycraft.kuayue.overhead_line.client;

import com.mojang.blaze3d.vertex.PoseStack;
import com.simibubi.create.AllSpecialTextures;
import net.createmod.catnip.outliner.AABBOutline;
import net.createmod.catnip.render.PonderRenderTypes;
import net.createmod.catnip.render.SuperRenderTypeBuffer;
import net.minecraft.client.renderer.LightTexture;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

/**
 * Create-style glue cube used for support IK goals in the editor preview and for wire endpoint
 * hints in the world. Bounds are rendered in the caller's local pose space; the caller places
 * the pose (the editor preview includes its camera, the world renderer subtracts its camera).
 */
public final class GlueBoxOutline extends AABBOutline {
    /** UML, IK and Create outlines all use blocks: 0.15 blocks = 2.4 Blockbench pixels. */
    public static final float GOAL_SIZE = .15f;
    public static final int EDITOR_COLOR = 0x68C586;

    private float opacity = 1f;

    public GlueBoxOutline(int color) {
        super(new AABB(0, 0, 0, GOAL_SIZE, GOAL_SIZE, GOAL_SIZE));
        getParams().colored(color).withFaceTextures(AllSpecialTextures.GLUE, AllSpecialTextures.GLUE)
                .disableLineNormals().disableCull().lineWidth(1 / 64f);
    }

    public void setColor(int color) {
        getParams().colored(color);
    }

    public void setOpacity(float opacity) {
        if (!Float.isFinite(opacity) || opacity < 0 || opacity > 1)
            throw new IllegalArgumentException("Glue box opacity must be between 0 and 1");
        this.opacity = opacity;
    }

    public void setCentered(Vec3 center, double halfSize) {
        setBounds(new AABB(center.x - halfSize, center.y - halfSize, center.z - halfSize,
                center.x + halfSize, center.y + halfSize, center.z + halfSize));
    }

    @Override
    public void render(PoseStack pose, SuperRenderTypeBuffer buffers, Vec3 camera, float partialTick) {
        params.loadColor(colorTemp);
        colorTemp.w *= opacity;
        minPosTemp1.set((float) bb.minX, (float) bb.minY, (float) bb.minZ);
        maxPosTemp1.set((float) bb.maxX, (float) bb.maxY, (float) bb.maxZ);
        renderBoxFaces(pose, buffers, false, null, minPosTemp1, maxPosTemp1, colorTemp, LightTexture.FULL_BRIGHT);
        renderBoxEdges(pose, buffers.getBuffer(PonderRenderTypes.outlineSolid()),
                minPosTemp1, maxPosTemp1, params.getLineWidth(), colorTemp,
                LightTexture.FULL_BRIGHT, true);
    }
}
