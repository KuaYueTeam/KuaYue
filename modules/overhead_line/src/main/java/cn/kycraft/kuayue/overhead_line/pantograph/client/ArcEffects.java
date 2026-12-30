package cn.kycraft.kuayue.overhead_line.pantograph.client;

import cn.kycraft.kuayue.KuaYue;
import cn.kycraft.kuayue.overhead_line.pantograph.network.PantographArcPayload;
import cn.kycraft.lattice.audio.SpatialAudio;
import com.mojang.blaze3d.vertex.VertexConsumer;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundSource;
import net.neoforged.neoforge.client.event.RenderLevelStageEvent;
import org.joml.Matrix4f;
import org.joml.Vector3f;

import java.util.ArrayList;
import java.util.List;
import java.util.SplittableRandom;

/** Short, additive flashes. The server sends one contact point, never a stream of particles. */
final class ArcEffects {
    private static final SoundEvent SOUND = SoundEvent.createVariableRangeEvent(
            ResourceLocation.fromNamespaceAndPath(KuaYue.MODID, "pantograph.arc"));
    private static final List<Flash> FLASHES = new ArrayList<>();
    private record Flash(PantographArcPayload arc, long tick) {}

    static void play(PantographArcPayload arc) {
        var level = Minecraft.getInstance().level;
        if (level == null || !level.dimension().location().equals(arc.dimension())) return;
        FLASHES.add(new Flash(arc, level.getGameTime()));
        var point = arc.point();
        SpatialAudio.playPcm(SOUND, SoundSource.BLOCKS, point, .95f, 1, new ArcSound(arc.seed()));
    }

    static void tick(ClientLevel level) {
        if (level == null) FLASHES.clear();
        else if (!FLASHES.isEmpty()) FLASHES.removeIf(flash ->
                level.getGameTime() - flash.tick >= 3 || !level.dimension().location().equals(flash.arc.dimension()));
    }

    static void render(RenderLevelStageEvent event) {
        if (FLASHES.isEmpty() || event.getStage() != RenderLevelStageEvent.Stage.AFTER_PARTICLES) return;
        var mc = Minecraft.getInstance();
        if (mc.level == null) return;
        var camera = event.getCamera();
        var stack = event.getPoseStack();
        var buffers = mc.renderBuffers().bufferSource();
        var type = RenderType.lightning();
        var out = buffers.getBuffer(type);
        for (var flash : FLASHES) {
            float age = mc.level.getGameTime() - flash.tick + event.getPartialTick().getGameTimeDeltaPartialTick(false);
            float brightness = Math.max(0, 1 - age / 3);
            var offset = flash.arc.point().subtract(camera.getPosition());
            stack.pushPose();
            stack.translate(offset.x, offset.y, offset.z);
            stack.mulPose(camera.rotation());
            // Keep the core visible above the radius of the contact wire.
            stack.translate(0, 0, .04);
            var matrix = stack.last().pose();
            var axis = camera.rotation().transformInverse(flash.arc.direction().toVector3f());
            bolt(matrix, out, axis, flash.arc.seed(), age, brightness);
            stack.popPose();
        }
        buffers.endBatch(type);
    }

    // Short angular ribbon swept behind the sliding plate. The two colours share the same bends.
    private static void bolt(Matrix4f matrix, VertexConsumer out, Vector3f axis, long seed, float age, float light) {
        var random = new SplittableRandom(seed);
        float stretch = .25f + .05f * age;
        float dx = -axis.x * stretch, dy = -axis.y * stretch;
        float kink = random.nextFloat(.06f, .095f) * (1 + .25f * (int) age);
        float[] x = {0, dx * .36f, dx * .53f, dx * .80f, dx};
        float[] y = {0, dy * .36f - kink, dy * .53f - .024f, dy * .80f - kink * .7f, dy};
        for (int layer = 0; layer < 3; layer++) {
            float width = switch (layer) { case 0 -> .052f; case 1 -> .021f; default -> .009f; };
            int color = switch (layer) { case 0 -> 0x2956ff; case 1 -> 0x288aff; default -> 0xe5ffff; };
            int alpha = (int) (light * (layer == 0 ? 90 : 255));
            for (int i = 0; i < 4; i++) {
                float u = x[i+1] - x[i], v = y[i+1] - y[i];
                float scale = width / Math.max(.001f, (float) Math.hypot(u, v));
                float a = v * scale, b = -u * scale;
                vertex(matrix, out, x[i] - a, y[i] - b, color, alpha);
                vertex(matrix, out, x[i] + a, y[i] + b, color, alpha);
                vertex(matrix, out, x[i+1] + a, y[i+1] + b, color, alpha);
                vertex(matrix, out, x[i+1] - a, y[i+1] - b, color, alpha);
            }
        }
        for (int i = 0; i < 4; i++) {
            float u = dx * random.nextFloat(.25f, .72f) + random.nextFloat(-.055f, .055f);
            float v = random.nextFloat(-.135f, .095f);
            float px = u * (.7f + age), py = v * (.7f + age) - .021f * age * age;
            int alpha = (int) (light * 230);
            vertex(matrix, out, px, py - .005f, 0xffdf91, alpha);
            vertex(matrix, out, px, py + .005f, 0xffdf91, alpha);
            vertex(matrix, out, px + .32f * u, py + .32f * v + .004f, 0xff9a45, alpha);
            vertex(matrix, out, px + .32f * u, py + .32f * v - .004f, 0xff9a45, alpha);
        }
    }

    private static void vertex(Matrix4f pose, VertexConsumer out, float x, float y, int rgb, int alpha) {
        out.addVertex(pose, x, y, 0).setColor(alpha << 24 | rgb);
    }
}
