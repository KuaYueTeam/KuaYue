package cn.kycraft.kuayue.overhead_line.render;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.phys.Vec3;
import org.joml.Matrix4f;
import org.joml.Vector3f;

import java.util.function.ToIntFunction;

public final class CachedCurveRenderer {
    private static final int WIRE_COLOR = 0xFF50545A;

    private CachedCurveRenderer() {}

    private static final class WireRenderType {
        private static final RenderType TYPE = RenderType.entitySolid(
                ResourceLocation.withDefaultNamespace("textures/misc/white.png"));
    }

    public static RenderType renderType() {
        return WireRenderType.TYPE;
    }

    public static void render(RenderCurve curve, PoseStack.Pose pose, VertexConsumer out,
                              Vec3 camera, ClientLevel level) {
        if (!curve.wireRuns().isEmpty()) {
            renderWire(curve, pose, out, camera, pos -> LevelRenderer.getLightColor(level, pos));
        }
        for (RenderCurve.Segment segment : curve.segments()) {
            int light = LevelRenderer.getLightColor(level, segment.lightPos);
            quad(out, pose, segment, camera, light, segment.up, -1, 0, 1, 5, 4);
            quad(out, pose, segment, camera, light, segment.right, 1, 1, 2, 6, 5);
            quad(out, pose, segment, camera, light, segment.up, 1, 2, 3, 7, 6);
            quad(out, pose, segment, camera, light, segment.right, -1, 3, 0, 4, 7);
            quad(out, pose, segment, camera, light, segment.tangent, -1, 3, 2, 1, 0);
            quad(out, pose, segment, camera, light, segment.tangent, 1, 4, 5, 6, 7);
        }
    }

    static void renderWire(RenderCurve curve, PoseStack.Pose pose, VertexConsumer out,
                           Vec3 camera, ToIntFunction<BlockPos> lightAt) {
        var lightPos = new BlockPos.MutableBlockPos();
        var scratch = new Vector3f();
        var corners = new float[24];
        int color = curve.wireColor();
        double half = curve.wireHalfWidth();
        for (RenderCurve.WireRun run : curve.wireRuns()) {
            Vec3 from = run.from();
            Vec3 to = run.to();
            Vec3 right = run.right();
            Vec3 up = run.up();
            Vec3 tangent = run.tangent();
            double dx = to.x - from.x, dy = to.y - from.y, dz = to.z - from.z;
            double x = from.x - camera.x, y = from.y - camera.y, z = from.z - camera.z;
            int strips = curve.lightStrips(run);
            setRing(corners, 0, pose.pose(), scratch, right, up, x, y, z, half);
            for (int i = 1; i <= strips; i++) {
                double t = (double) i / strips;
                double mid = (i - 0.5) / strips;
                int light = lightAt.applyAsInt(lightPos.set(from.x + mid * dx, from.y + mid * dy, from.z + mid * dz));
                setRing(corners, 4, pose.pose(), scratch, right, up, x + t * dx, y + t * dy, z + t * dz, half);
                wireQuad(out, pose, scratch, corners, color, light, up, -1, 0, 1, 5, 4);
                wireQuad(out, pose, scratch, corners, color, light, right, 1, 1, 2, 6, 5);
                wireQuad(out, pose, scratch, corners, color, light, up, 1, 2, 3, 7, 6);
                wireQuad(out, pose, scratch, corners, color, light, right, -1, 3, 0, 4, 7);
                if (i == 1) wireQuad(out, pose, scratch, corners, color, light, tangent, -1, 3, 2, 1, 0);
                if (i == strips) wireQuad(out, pose, scratch, corners, color, light, tangent, 1, 4, 5, 6, 7);
                System.arraycopy(corners, 12, corners, 0, 12);
            }
        }
    }

    private static void setRing(float[] corners, int start, Matrix4f pose, Vector3f scratch,
                                Vec3 right, Vec3 up, double x, double y, double z, double half) {
        for (int i = 0; i < 4; i++) {
            double side = i == 1 || i == 2 ? half : -half;
            double top = i >= 2 ? half : -half;
            pose.transformPosition((float) (x + side * right.x + top * up.x),
                    (float) (y + side * right.y + top * up.y), (float) (z + side * right.z + top * up.z), scratch);
            int index = (start + i) * 3;
            corners[index] = scratch.x;
            corners[index + 1] = scratch.y;
            corners[index + 2] = scratch.z;
        }
    }

    private static void wireQuad(VertexConsumer out, PoseStack.Pose pose, Vector3f scratch, float[] corners,
                                 int color, int light, Vec3 normal, int sign, int a, int b, int c, int d) {
        pose.transformNormal((float) (normal.x * sign), (float) (normal.y * sign), (float) (normal.z * sign), scratch);
        wireVertex(out, corners, color, light, scratch, a);
        wireVertex(out, corners, color, light, scratch, b);
        wireVertex(out, corners, color, light, scratch, c);
        wireVertex(out, corners, color, light, scratch, d);
    }

    private static void wireVertex(VertexConsumer out, float[] corners, int color, int light, Vector3f normal, int corner) {
        int i = corner * 3;
        out.addVertex(corners[i], corners[i + 1], corners[i + 2], color, 0.5f, 0.5f,
                OverlayTexture.NO_OVERLAY, light, normal.x, normal.y, normal.z);
    }

    private static void quad(VertexConsumer out, PoseStack.Pose pose, RenderCurve.Segment segment,
                             Vec3 camera, int light, Vec3 normal, int sign, int a, int b, int c, int d) {
        float nx = (float) (normal.x * sign);
        float ny = (float) (normal.y * sign);
        float nz = (float) (normal.z * sign);
        vertex(out, pose, segment.corner(a), camera, light, nx, ny, nz);
        vertex(out, pose, segment.corner(b), camera, light, nx, ny, nz);
        vertex(out, pose, segment.corner(c), camera, light, nx, ny, nz);
        vertex(out, pose, segment.corner(d), camera, light, nx, ny, nz);
    }

    private static void vertex(VertexConsumer out, PoseStack.Pose pose, Vec3 point, Vec3 camera,
                               int light, float nx, float ny, float nz) {
        out.addVertex(pose, (float) (point.x - camera.x), (float) (point.y - camera.y),
                        (float) (point.z - camera.z))
                .setColor(WIRE_COLOR)
                .setUv(0.5f, 0.5f)
                .setOverlay(OverlayTexture.NO_OVERLAY)
                .setLight(light)
                .setNormal(pose, nx, ny, nz);
    }
}
