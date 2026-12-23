package cn.kycraft.kuayue.coupling.client;

import cn.kycraft.kuayue.coupling.attachment.TrainLine;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.math.Axis;

import net.createmod.catnip.render.CachedBuffers;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.world.inventory.InventoryMenu;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.Vec3;

import org.jetbrains.annotations.Nullable;

/** The car carries the plug or valve. A single flexible span joins the two moving outlets. */
enum FlexibleLinkRenderer {
    // Model coordinates in sixteenths, measured from the centre of a north-facing block.
    AIR(4.6, -.9, .625),
    CONTROL(3.875, .6, .55),
    COMMUNICATION(3.875, .6, .425),
    POWER(3.875, .6, .70);

    static final RenderType METAL = RenderType.entityCutout(InventoryMenu.BLOCK_ATLAS);
    private static final double PIXEL = 1.0 / 16;
    private static final double FERRULE = .8 * PIXEL;
    private final double inset;
    private final double height;
    private final double radius;

    FlexibleLinkRenderer(double inset, double height, double radius) {
        this.inset = inset * PIXEL;
        this.height = height * PIXEL;
        this.radius = radius * PIXEL;
    }

    static @Nullable FlexibleLinkRenderer forLine(TrainLine line) {
        if (line.equals(TrainLine.BRAKE) || line.equals(TrainLine.RESERVOIR)) return AIR;
        if (line.equals(TrainLine.CONTROL)) return CONTROL;
        if (line.equals(TrainLine.INFORMATION)) return COMMUNICATION;
        if (line.equals(TrainLine.POWER)) return POWER;
        return null;
    }

    void render(
            PoseStack pose,
            MultiBufferSource buffers,
            Vec3 a,
            Vec3 b,
            int light,
            double drop,
            float progress) {
        var span = a.subtract(b);
        double half = span.length() * .5;
        if (half <= (this == AIR ? FERRULE : .01) || half > 3) return;
        var rubber = buffers.getBuffer(CarriageLinkRenderer.SPAN);
        var mid = a.lerp(b, .5);
        pose.pushPose();
        pose.translate(mid.x, mid.y, mid.z);
        pose.mulPose(Axis.YP.rotation((float) Math.atan2(span.x, span.z)));
        pose.mulPose(Axis.XN.rotation((float) Math.atan2(span.y, span.horizontalDistance())));
        halfSpan(pose.last(), rubber, half, light, drop, progress);
        pose.mulPose(Axis.YP.rotationDegrees(180));
        halfSpan(pose.last(), rubber, half, light, drop, progress);
        if (this == AIR && progress < .96) {
            // The two ferrules meet as the hoses swing into the centre.
            double gap = (half - FERRULE) * (1 - progress);
            double bottom =
                    -(drop * progress + .55 * (1 - progress)) + .105 * Math.sin(Math.PI * progress);
            for (int side : new int[] {-1, 1}) {
                pose.pushPose();
                pose.translate(0, bottom, side * (FERRULE + gap));
                pose.scale(.95f, .95f, .51f);
                pose.translate(-.5, -3.25 * PIXEL, -.5);
                CachedBuffers.partial(
                                CouplingClientSetup.HOSE_JOINT, Blocks.AIR.defaultBlockState())
                        .light(light)
                        .renderInto(pose, buffers.getBuffer(METAL));
                pose.popPose();
            }
        } else if (this == AIR) {
            pose.translate(-.5, -3.25 * PIXEL - drop, -.5);
            CachedBuffers.partial(CouplingClientSetup.HOSE_JOINT, Blocks.AIR.defaultBlockState())
                    .light(light)
                    .renderInto(pose, buffers.getBuffer(METAL));
        }
        pose.popPose();
    }

    double cableDrop() {
        return height + 3.5 * PIXEL;
    }

    void toHand(
            PoseStack pose,
            MultiBufferSource buffers,
            Vec3 a,
            Vec3 b,
            int light,
            boolean firstPerson) {
        var out = buffers.getBuffer(CarriageLinkRenderer.SPAN);
        var chord = b.subtract(a);
        if (chord.lengthSqr() < 1e-5) return;
        var side = chord.cross(new Vec3(0, 1, 0));
        side = side.lengthSqr() < 1e-6 ? new Vec3(radius, 0, 0) : side.normalize().scale(radius);
        double sag = Math.min(firstPerson ? .082 : .35, chord.length() * .24);
        Vec3[] prev = null;
        for (int i = 0; i <= 12; i++) {
            double t = i / 12d;
            var centre = a.lerp(b, t).add(0, -4 * sag * t * (1 - t), 0);
            var up = side.cross(chord.add(0, -4 * sag * (1 - 2 * t), 0)).normalize().scale(radius);
            var ring =
                    new Vec3[] {
                        centre.add(side).add(up),
                        centre.subtract(side).add(up),
                        centre.subtract(side).subtract(up),
                        centre.add(side).subtract(up)
                    };
            if (prev != null) strip(pose.last(), out, prev, ring, light);
            prev = ring;
        }
    }

    private void halfSpan(
            PoseStack.Pose pose,
            VertexConsumer out,
            double half,
            int light,
            double drop,
            float progress) {
        // Match the four bends in the stationary OBJ. Only the air hose has a rigid centre joint.
        Vec3[] start, shoulder, knee, foot, end;
        if (this == AIR) {
            double run = half - FERRULE;
            double stretch = run / drop * (3.85 / 3.8);
            start = ring(half, 0, .73, .68 * stretch);
            shoulder = ring(half - run * .27, -.315 * drop, .855, .52 * stretch);
            knee = ring(half - run * .555, -.765 * drop, .77, .64 * stretch);
            foot = ring(FERRULE + run * .12, -.987 * drop, .29, .956 * stretch);
            end = ring(FERRULE, -drop, 0, 1);
            if (progress < 1) {
                double lift = .105 * Math.sin(Math.PI * progress);
                swing(shoulder, half - .06, -.125, progress, lift * .21);
                swing(knee, half - .085, -.32, progress, lift * .62);
                swing(foot, half - .035, -.47, progress, lift * .9);
                swing(end, half, -.55, progress, lift);
            }
        } else {
            // A jumper is continuous. Keep the wire gauge constant when the cars move apart.
            drop += .09 * (1 - progress) * Math.sin(2 * Math.PI * progress);
            double stretch = half / inset;
            start = ring(half, 0, .65, .76);
            shoulder = ring(half * .76, -.30 * drop, .885, .465 * stretch);
            knee = ring(half * .53, -.70 * drop, .815, .58 * stretch);
            foot = ring(half * .28, -.92 * drop, .47, .88 * stretch);
            end = ring(0, -drop, 0, 1);
        }
        strip(pose, out, start, shoulder, light);
        strip(pose, out, shoulder, knee, light);
        strip(pose, out, knee, foot, light);
        strip(pose, out, foot, end, light);
    }

    private void swing(Vec3[] points, double z, double y, float progress, double lift) {
        var initial = ring(z, y, 1, .12);
        for (int i = 0; i < 4; i++)
            points[i] = initial[i].lerp(points[i], progress).add(0, lift, 0);
    }

    private Vec3[] ring(double z, double y, double dy, double dz) {
        double scale = radius / Math.hypot(dy, dz);
        double h = dz * scale;
        double d = dy * scale;
        return new Vec3[] {
            new Vec3(radius, y - h, z + d), new Vec3(-radius, y - h, z + d),
            new Vec3(-radius, y + h, z - d), new Vec3(radius, y + h, z - d)
        };
    }

    private static void strip(
            PoseStack.Pose pose, VertexConsumer out, Vec3[] a, Vec3[] b, int light) {
        for (int i = 0; i < 4; i++) {
            int j = (i + 1) % 4;
            Vec3 normal = a[j].subtract(a[i]).cross(b[i].subtract(a[i])).normalize();
            point(pose, out, a[i], normal, light, 0, 0);
            point(pose, out, a[j], normal, light, 1, 0);
            point(pose, out, b[j], normal, light, 1, 1);
            point(pose, out, b[i], normal, light, 0, 1);
        }
    }

    private static void point(
            PoseStack.Pose pose, VertexConsumer out, Vec3 p, Vec3 n, int light, float u, float v) {
        out.addVertex(pose, (float) p.x, (float) p.y, (float) p.z)
                .setColor(0xff0a0b10)
                .setUv(u, v)
                .setOverlay(OverlayTexture.NO_OVERLAY)
                .setLight(light)
                .setNormal(pose, (float) n.x, (float) n.y, (float) n.z);
    }
}
