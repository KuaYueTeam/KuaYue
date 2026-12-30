package cn.kycraft.kuayue.interlocking.signal.turnout;

import static cn.kycraft.kuayue.interlocking.signal.turnout.TurnoutItem.Selection;

import cn.kycraft.kuayue.interlocking.signal.SignalModule;

import com.mojang.blaze3d.platform.InputConstants;
import com.mojang.blaze3d.vertex.*;

import net.minecraft.client.*;
import net.minecraft.client.renderer.*;
import net.minecraft.client.renderer.blockentity.BlockEntityRenderer;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.phys.*;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.*;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.*;
import net.neoforged.neoforge.client.settings.KeyConflictContext;
import net.neoforged.neoforge.network.PacketDistributor;

import org.lwjgl.glfw.GLFW;

@EventBusSubscriber(modid = "kuayue", value = Dist.CLIENT)
public final class TurnoutRenderer implements BlockEntityRenderer<LogicalTurnoutBlockEntity> {
    private static final KeyMapping NEXT =
            new KeyMapping(
                    "切换转辙机方向",
                    KeyConflictContext.IN_GAME,
                    InputConstants.Type.KEYSYM,
                    GLFW.GLFW_KEY_R,
                    "跨越 · 测绘");
    private static final RenderType METAL =
            RenderType.entityCutoutNoCull(
                    ResourceLocation.withDefaultNamespace("textures/block/white_concrete.png"));

    @EventBusSubscriber(modid = "kuayue", value = Dist.CLIENT, bus = EventBusSubscriber.Bus.MOD)
    public static final class Registration {
        @SubscribeEvent(priority = EventPriority.LOWEST)
        public static void bake(ModelEvent.ModifyBakingResult event) {
            TurnoutTrackModel.bake(event);
        }

        @SubscribeEvent
        public static void baked(ModelEvent.BakingCompleted event) {
            Minecraft.getInstance().execute(TurnoutRails::reload);
        }

        @SubscribeEvent
        public static void keys(RegisterKeyMappingsEvent e) {
            e.register(NEXT);
        }

        @SubscribeEvent
        public static void register(EntityRenderersEvent.RegisterRenderers e) {
            e.registerBlockEntityRenderer(
                    SignalModule.LOGICAL_TURNOUT.getBlockEntity().getEntry(),
                    c -> new TurnoutRenderer());
        }
    }

    private static Selection held() {
        var mc = Minecraft.getInstance();
        if (mc.player == null || mc.screen != null) return null;
        var stack = mc.player.getMainHandItem();
        return stack.getItem() instanceof TurnoutItem
                ? TurnoutItem.selection(stack, mc.level)
                : null;
    }

    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public static void scroll(InputEvent.MouseScrollingEvent e) {
        var f = held();
        if (f == null || !NEXT.isDown() || e.getScrollDeltaY() == 0) return;
        e.setCanceled(true);
        PacketDistributor.sendToServer(new TurnoutItem.Cycle(e.getScrollDeltaY() > 0 ? 1 : -1));
    }

    @SubscribeEvent
    public static void preview(RenderLevelStageEvent e) {
        if (e.getStage() != RenderLevelStageEvent.Stage.AFTER_PARTICLES) return;
        var s = held();
        if (s == null) return;
        Vec3 eye = e.getCamera().getPosition(), base = s.site().getLocation();
        var pose = e.getPoseStack();
        pose.pushPose();
        pose.translate(base.x - eye.x, base.y - eye.y, base.z - eye.z);
        var render = Minecraft.getInstance().renderBuffers().bufferSource();
        var line = render.getBuffer(RenderType.lines());
        var level = Minecraft.getInstance().level;
        for (long packed : s.sites()) {
            var p = BlockPos.of(packed);
            if (p.distToCenterSqr(eye) > 32 * 32 || !level.hasChunkAt(p)
                    || !level.getBlockState(p).canBeReplaced()) continue;
            LevelRenderer.renderLineBox(
                    pose,
                    line,
                    new AABB(p)
                            .move(-base.x, -base.y, -base.z)
                            .deflate(.055, .40, .055)
                            .move(0, -.25, 0),
                    .27f,
                    .89f,
                    .87f,
                    .72f);
        }
        render.endBatch(RenderType.lines());
        var rails = base.distanceToSqr(eye) > 32 * 32 ? null : TurnoutRails.preview(s);
        if (rails != null) {
            pose.pushPose();
            pose.translate(0, .018, 0);
            rails.draw(
                    pose,
                    render.getBuffer(RenderType.cutoutMipped()),
                    LightTexture.FULL_BRIGHT,
                    .5,
                    true);
            render.endBatch(RenderType.cutoutMipped());
            pose.popPose();
        }
        var mesh = new Mesh(pose, render.getBuffer(METAL), LightTexture.FULL_BRIGHT);
        var side = right(s.axis());
        mesh.beam(
                new Vec3(0, .31, 0).add(side.scale(-2)),
                new Vec3(0, .31, 0).add(side.scale(2)),
                .035,
                .022,
                0xffffc14a);
        render.endBatch(METAL);
        pose.popPose();
    }

    @Override
    public AABB getRenderBoundingBox(LogicalTurnoutBlockEntity be) {
        var rails = TurnoutRails.get(be);
        return new AABB(be.getBlockPos()).inflate(rails == null ? 10 : rails.length() + 4);
    }

    @Override
    public void render(
            LogicalTurnoutBlockEntity be,
            float partial,
            PoseStack pose,
            MultiBufferSource buffers,
            int light,
            int overlay) {
        var s = be.selection;
        Vec3 origin = Vec3.atLowerCornerOf(be.getBlockPos());
        Vec3 box = new Vec3(.5, 0, .5);
        pose.pushPose();
        var rails = TurnoutRails.get(be);
        if (rails != null && s != null) {
            var toe = s.site().getLocation().subtract(origin);
            pose.pushPose();
            pose.translate(toe.x, toe.y, toe.z);
            rails.draw(
                    pose,
                    buffers.getBuffer(RenderType.cutoutMipped()),
                    light,
                    be.position(partial),
                    false);
            pose.popPose();
        }
        var m = new Mesh(pose, buffers.getBuffer(METAL), light);
        Vec3 axis = s == null ? new Vec3(1, 0, 0) : s.axis(), side = right(axis);
        double offset =
                s == null ? 0 : s.site().getLocation().subtract(origin).subtract(box).dot(side);
        // Mirror the housing and both rods about the track. Opposite motors can
        // occupy the same sleeper without their tie bars sharing a plane.
        Vec3 facing = axis.scale(offset > 0 ? -1 : 1);
        box = box.add(facing.scale(1.5 / 16));
        axis = facing.scale(13.0 / 16);
        double stroke = be.position(partial);
        m.casePart(box, axis, .49, .34, .04, .12, 0xff343c40);
        m.casePart(box, axis, .46, .30, .12, .34, 0xff606d6a);
        m.casePart(box, axis, .47, .32, .34, .40, 0xff909c93);
        m.casePart(box.add(axis.scale(-.21)), axis, .016, .33, .4, .42, 0xff424d4a);
        m.casePart(box.add(axis.scale(.21)), axis, .016, .33, .4, .42, 0xff424d4a);
        m.casePart(box, axis, .11, .105, .4, .41, 0xffffc446);
        for (int sign : new int[] {-1, 1}) {
            m.casePart(box.add(axis.scale(sign * .385)), axis, .034, .24, .398, .415, 0xff596762);
            for (int k : new int[] {-1, 1})
                m.casePart(
                        box.add(axis.scale(sign * .385)).add(side.scale(k * .23)),
                        axis,
                        .025,
                        .026,
                        .415,
                        .44,
                        0xffc6cecc);
        }
        m.casePart(box.add(axis.scale(.30)), axis, .052, .072, .08, .38, 0xff475149);
        m.casePart(box.add(axis.scale(.30)), axis, .05, .067, .411, .433, 0xff343c40);
        if (be.cranked) {
            var h = box.add(0, .66, 0);
            m.beam(box.add(0, .40, 0), h, .035, .035, 0xff919a94);
            var end =
                    h.add(axis.scale(.23 * Math.cos(stroke * 32)))
                            .add(side.scale(.23 * Math.sin(stroke * 32)));
            m.beam(h, end, .026, .035, 0xffabb3b0);
            m.beam(end, end.add(0, .14, 0), .042, .03, 0xffb8311c);
        }
        if (s != null) {
            if (be.follower
                    && be.parent != null
                    && be.getLevel().getBlockEntity(be.parent)
                            instanceof LogicalTurnoutBlockEntity host)
                rails = TurnoutRails.get(host);
            if (rails != null && be.slip && be.follower) {
                var middle = BlockPos.containing(s.site().getLocation().subtract(s.axis().scale(.4)));
                movableFrog(m, rails.profile, middle.getBottomCenter().subtract(origin),
                        s.axis(), side.scale(Math.signum(offset)), box,
                        s.normal() == 0 ? stroke : 1 - stroke);
            } else if (rails != null) {
                Vec3 originOfRails = s.site().getLocation().subtract(origin);
                Vec3 from = box.add(0, .21, 0).add(facing.scale(1.0 / 16));
                double along = from.subtract(originOfRails).dot(s.axis());
                var rod = rails.rod(along, stroke);
                var elbow = from.add(side.scale(Math.copySign(.54, offset)));
                var joint = elbow.add(s.axis().scale(rod.along() - along));
                var center = joint.add(side.scale(originOfRails.subtract(joint).dot(side)));
                var leftShoe = center.add(side.scale(rod.left()));
                var rightShoe = center.add(side.scale(rod.right()));
                m.beam(from, elbow, .081, .064, 0xff4c5753);
                if (joint.distanceToSqr(elbow) > .0001)
                    m.beam(elbow, joint, .056, .045, 0xff49483f);
                m.beam(joint, offset > 0 ? rightShoe : leftShoe, .053, .036, 0xff343a3b);
                for (var shoe : new Vec3[] {leftShoe, rightShoe}) {
                    m.casePart(shoe, axis, .117, .079, -.035, .065, 0xff49483f);
                    m.casePart(shoe, axis, .05, .042, .065, .094, 0xffb8b6a7);
                }
                var delta = facing.scale(2.5 / 16);
                double unlock =
                        be.phase == PointMachine.Phase.UNLOCKING ? (be.reverse ? .025 : -.025) : 0;
                m.beam(
                        from.add(delta),
                        (offset > 0 ? leftShoe : rightShoe).add(delta).add(side.scale(unlock)),
                        .022,
                        .024,
                        0xffa8b6bb);
            }
        }
        pose.popPose();
    }

    // The two frog drives sit across the short shared track block. Each has its own
    // throw and detector rods. Keep both moving tips inside the stock rail profile.
    private static void movableFrog(Mesh mesh, TurnoutTrackModel.Profile rail, Vec3 middle,
            Vec3 axis, Vec3 inward, Vec3 box, double stroke) {
        double height = rail.top() - .04;
        double width = Math.min(.066, rail.width() * .42);
        var base = middle.add(0, height, 0)
                .subtract(inward.scale(rail.half() - rail.width() * .5 - width));
        var joint = base.add(inward.scale(.13 * stroke));
        for (int sign : new int[] {-1, 1}) {
            var tip = joint.add(axis.scale(.035 * sign));
            var heel = base.add(axis.scale(.86 * sign)).add(inward.scale(.16));
            mesh.beam(heel, heel.lerp(tip, .58), width, .043, 0xff818281);
            mesh.beam(heel.lerp(tip, .58), tip, width * .58, .04, 0xffbfc1ba);
        }
        var shoe = joint.add(0, -.075, 0);
        mesh.casePart(shoe, axis, .22, .078, -.039, .041, 0xff555953);
        for (int sign : new int[] {-1, 1}) {
            var offset = axis.scale(.13 * sign);
            var start = box.add(offset).add(0, .19, 0);
            mesh.beam(start, start.add(inward.scale(.49)), .056, .048, 0xff393f40);
            mesh.beam(start.add(inward.scale(.47)), shoe.add(offset),
                    sign < 0 ? .034 : .022, .022, 0xffa6aaa5);
        }
    }

    private static Vec3 right(Vec3 a) {
        return new Vec3(-a.z, 0, a.x);
    }

    private record Mesh(PoseStack pose, VertexConsumer v, int light) {
        void casePart(
                Vec3 center,
                Vec3 axis,
                double length,
                double width,
                double lo,
                double hi,
                int color) {
            var p = center.add(0, (lo + hi) / 2, 0);
            beam(
                    p.add(axis.scale(-length)),
                    p.add(axis.scale(length)),
                    width,
                    (hi - lo) / 2,
                    color);
        }

        void beam(Vec3 a, Vec3 b, double w, double h, int color) {
            Vec3 d = b.subtract(a).normalize();
            Vec3 u = (Math.abs(d.y) > .99 ? new Vec3(1, 0, 0) : right(d).normalize()).scale(w);
            Vec3 v = d.cross(u).normalize().scale(h);
            Vec3[] corners = {u.add(v), u.subtract(v), u.add(v).scale(-1), v.subtract(u)};
            for (int i = 0; i < 4; i++) {
                var p = corners[i];
                var q = corners[(i + 1) % 4];
                quad(a.add(p), b.add(p), b.add(q), a.add(q), p.add(q).normalize(), color);
            }
            quad(
                    a.add(corners[0]),
                    a.add(corners[1]),
                    a.add(corners[2]),
                    a.add(corners[3]),
                    d.scale(-1),
                    color);
            quad(
                    b.add(corners[0]),
                    b.add(corners[1]),
                    b.add(corners[2]),
                    b.add(corners[3]),
                    d,
                    color);
        }

        void quad(Vec3 a, Vec3 b, Vec3 c, Vec3 d, Vec3 n, int color) {
            vertex(a, n, color);
            vertex(b, n, color);
            vertex(c, n, color);
            vertex(d, n, color);
        }

        void vertex(Vec3 p, Vec3 normal, int color) {
            v.addVertex(pose.last().pose(), (float) p.x, (float) p.y, (float) p.z)
                    .setColor(color)
                    .setUv(.5f, .5f)
                    .setOverlay(OverlayTexture.NO_OVERLAY)
                    .setLight(light)
                    .setNormal(pose.last(), (float) normal.x, (float) normal.y, (float) normal.z);
        }
    }
}
