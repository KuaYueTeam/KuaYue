package cn.kycraft.kuayue.overhead_line.client;

import cn.kycraft.kuayue.overhead_line.wire.IceRoot;
import cn.kycraft.kuayue.overhead_line.wire.WireDroppers;
import cn.kycraft.lattice.content.line.LineSamples;
import net.minecraft.core.particles.BlockParticleOption;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.world.level.block.Blocks;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.core.BlockPos;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.List;
import java.util.SplittableRandom;
import java.util.function.Consumer;
import java.util.function.Predicate;

/** Visual interpolation for a simulated cable. Contact roots share their slots with the server. */
final class WireIcicles {
    static final int INTERVAL = 10;
    static RenderType renderType() {
        return RenderType.entityTranslucentCull(ResourceLocation.withDefaultNamespace("textures/misc/white.png"));
    }
    private static final int FULL = 80;
    private static final double RANGE = 48;
    private final List<Drop> drops = new ArrayList<>();
    private List<Vec3> sampled;
    private List<LineSamples.Part> parts = List.of();
    private long updated;
    private boolean visible;

    static final class Drop {
        final double station, length, radius;
        int previous, ice;
        Vec3 root;
        LineSamples.Part part;
        int slot;
        final float lean, ridge;

        Drop(double station, double length, double radius, SplittableRandom random) {
            this.station = station;
            this.length = length;
            this.radius = radius;
            lean = random.nextFloat(-.48f, .48f);
            ridge = random.nextFloat(.22f, .58f);
        }
    }

    WireIcicles(Vec3 from, Vec3 to, long seed) {
        var random = new SplittableRandom(seed);
        double span = Math.hypot(to.x - from.x, to.z - from.z);
        // Water collects in short, uneven groups with bare wire between them.
        double at = random.nextDouble(.18, .7);
        while (at < span - .15) {
            int count = random.nextInt(2, 6);
            double longest = random.nextDouble(.11, .36);
            for (int i = 0; i < count && at < span - .15; i++) {
                double length = i == count / 2 ? longest : longest * random.nextDouble(.1, .77);
                drops.add(new Drop(at / span, length, .013 + length * random.nextDouble(.05, .076), random));
                at += random.nextDouble(.071, .157);
            }
            at += random.nextDouble(.23, 1.38);
        }
    }

    WireIcicles(LineSamples samples) {
        parts = samples.parts();
        int edge = 1;
        for (var part : parts) {
            var path = part.path();
            var points = path.points();
            for (int slot = 0; slot < part.size(); slot++) {
                var site = IceRoot.at(part, slot);
                if (site == null) continue;
                while (edge < points.size() - 1 && path.distanceAt(edge) < site.distance()) edge++;
                double a = path.distanceAt(edge - 1);
                double along = (site.distance() - a) / (path.distanceAt(edge) - a);
                double station = (edge - 1 + along) / (points.size() - 1);
                var random = new SplittableRandom(site.seed());
                double length = random.nextDouble(.38, .68);
                var drop = new Drop(station, length, .022 + length * .044, random);
                drop.part = part;
                drop.slot = slot;
                drop.root = path.at(site.distance());
                drops.add(drop);
            }
        }
    }

    void follow(long time, List<Vec3> points) {
        boolean fresh = sampled == null;
        sampled = points;
        updated = time;
        visible = false;
        for (var drop : drops) {
            drop.root = WireDroppers.sample(points, drop.station);
            int grade = drop.part.get(drop.slot);
            int target = switch (grade) { case 1 -> 12; case 2 -> 38; case 3 -> FULL; default -> 0; };
            drop.previous = fresh ? target : drop.ice;
            drop.ice = drop.previous + Math.clamp(target - drop.previous, -3, 5);
            visible |= drop.ice > 0 || drop.previous > 0;
        }
    }

    boolean hasBreaks() {
        for (var part : parts) if (part.flags() != 0) return true;
        return false;
    }

    void breakRoots(Consumer<Vec3> shards) {
        for (var drop : drops) {
            if ((drop.part.flags() & (1 << drop.slot)) == 0) continue;
            if (drop.ice != 0 || drop.previous != 0) shards.accept(drop.root);
            drop.ice = drop.previous = 0;
        }
    }

    static void shards(ClientLevel level, Vec3 point) {
        var particle = new BlockParticleOption(ParticleTypes.BLOCK, Blocks.ICE.defaultBlockState());
        for (int i = 0; i < 5; i++)
            level.addParticle(particle, point.x, point.y - .06, point.z,
                    level.random.nextGaussian() * .08, level.random.nextDouble() * .08,
                    level.random.nextGaussian() * .08);
    }

    void update(long time, List<Vec3> points, Predicate<BlockPos> snow) {
        sampled = points;
        updated = time;
        visible = false;
        for (Drop drop : drops) {
            drop.root = WireDroppers.sample(points, drop.station);
            drop.previous = drop.ice;
            boolean freezing = snow.test(BlockPos.containing(drop.root));
            drop.ice = Math.clamp(drop.ice + (freezing ? 2 : -1), 0, FULL);
            visible |= drop.ice > 0 || drop.previous > 0;
        }
    }

    boolean visible() {
        return visible;
    }

    List<Drop> drops() {
        return drops;
    }

    void render(ClientLevel level, PoseStack.Pose pose, VertexConsumer out, Vec3 camera, double partialTick,
                List<Vec3> points, double halfWidth) {
        if (!visible) return;
        double t = Math.clamp((level.getGameTime() - updated + partialTick) / INTERVAL, 0, 1);
        Vec3 tangent = points.getLast().subtract(points.getFirst()).multiply(1, 0, 1).normalize();
        for (Drop drop : drops) {
            if (drop.ice == 0 && drop.previous == 0) continue;
            double growth = (drop.previous + (drop.ice - drop.previous) * t) / FULL;
            Vec3 root = points == sampled ? drop.root : WireDroppers.sample(points, drop.station);
            double distance = root.distanceToSqr(camera);
            if (distance >= RANGE * RANGE || growth <= 0) continue;
            double scale = growth * Math.min(1, (RANGE * RANGE - distance) / 800);
            int light = LevelRenderer.getLightColor(level, BlockPos.containing(root));
            draw(pose, out, root.subtract(camera), tangent, drop, light, (float) halfWidth, (float) scale);
        }
    }

    // Four planar faces on the same axes as the square wire. A wide lip joins neighbouring drips.
    private static final int[] FACE = {0xba96c2df, 0xd5e6f7ff, 0xc483acce, 0xc5c5eaff};

    private static void draw(PoseStack.Pose pose, VertexConsumer out, Vec3 root, Vec3 tangent, Drop drop,
                             int light, float half, float growth) {
        float h = (float) drop.length * growth;
        float r = (float) drop.radius * (float) Math.sqrt(growth);
        if (h < .004f) return;
        float lip = Math.min(h * .35f, r);
        float bend = r * drop.lean;
        for (int i = 0; i < 4; i++) {
            float nx = (float) switch (i) {
                case 0 -> tangent.z;
                case 1 -> tangent.x;
                case 2 -> -tangent.z;
                default -> -tangent.x;
            };
            float nz = (float) switch (i) {
                case 0 -> -tangent.x;
                case 1 -> tangent.z;
                case 2 -> tangent.x;
                default -> -tangent.z;
            };
            // Shoulder, short prismatic shaft, and an offset chisel tip.
            float x = r * 3, z = half + r * .5f, y = half * .28f, shift = 0;
            for (int band = 0; band < 3; band++) {
                float nextX = switch (band) { case 0 -> r; case 1 -> r * .76f; default -> r * .13f; };
                float nextZ = switch (band) { case 0 -> r; case 1 -> r * .8f; default -> r * .25f; };
                float nextY = half + switch (band) {
                    case 0 -> lip;
                    case 1 -> lip + (h - lip) * drop.ridge;
                    default -> h;
                };
                float nextShift = band * bend;
                int color = band == 0 ? 0xc4d3ecfb : FACE[i];
                corner(pose, out, root, tangent, light, nx, nz, i, x, z, y, shift, color);
                corner(pose, out, root, tangent, light, nx, nz, (i+1)%4, x, z, y, shift, color);
                corner(pose, out, root, tangent, light, nx, nz, (i+1)%4, nextX, nextZ, nextY, nextShift, color);
                corner(pose, out, root, tangent, light, nx, nz, i, nextX, nextZ, nextY, nextShift, color);
                x = nextX;
                z = nextZ;
                y = nextY;
                shift = nextShift;
            }
        }
    }

    private static void corner(PoseStack.Pose pose, VertexConsumer out, Vec3 root, Vec3 tangent, int light,
                               float nx, float nz, int i, float x, float z, float down, float shift, int color) {
        float along = shift + (i == 1 || i == 2 ? x : -x);
        float across = i < 2 ? -z : z;
        out.addVertex(pose, (float) (root.x + tangent.x * along - tangent.z * across), (float) root.y - down,
                        (float) (root.z + tangent.z * along + tangent.x * across))
                .setColor(color).setUv(.5f, .5f).setOverlay(OverlayTexture.NO_OVERLAY)
                .setLight(light).setNormal(pose, nx, -.12f, nz);
    }
}
