package cn.kycraft.kuayue.coupling.client;

import cn.kycraft.kuayue.coupling.attachment.*;
import cn.kycraft.kuayue.coupling.network.TrainCouplingPayloads.LinkMotion;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;

import dev.engine_room.flywheel.lib.model.baked.PartialModel;

import net.createmod.catnip.render.CachedBuffers;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.*;
import net.minecraft.core.Direction;
import net.minecraft.core.particles.DustParticleOptions;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.HumanoidArm;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.*;
import net.neoforged.neoforge.client.event.ClientTickEvent;

import org.joml.Vector3f;

import java.util.*;

/** Only transient hand/animation state. Air and electrical continuity always come from the CDS. */
public final class LinkPreview {
    private static final Map<Integer, Motion> HELD = new HashMap<>();
    private static final Map<UUID, Motion> MOVING = new HashMap<>();
    private static Level world;
    static boolean pressed;

    private record Motion(LinkMotion event, long since) {
        float progress(float partial, int ticks) {
            float t = Math.clamp((world.getGameTime() - since + partial) / ticks, 0f, 1f);
            return t * t * (3 - 2 * t);
        }

        SocketHit source() {
            return SocketHit.find(world, event.vehicle(), event.pos(), event.port());
        }
    }

    private record Parts(PartialModel plug, PartialModel base, PartialModel lid, double pivot) {
        Parts(TrainLine line, double pivot) {
            this(model(line, "plug"), model(line, "base"), model(line, "lid"), pivot / 16);
        }

        private static PartialModel model(TrainLine line, String part) {
            return PartialModel.of(
                    ResourceLocation.fromNamespaceAndPath(
                            "kuayue", "block/fittings/" + line.id().getPath() + "_" + part));
        }
    }

    private static final Map<TrainLine, Parts> SOCKETS =
            Map.of(
                    TrainLine.CONTROL, new Parts(TrainLine.CONTROL, 10.44),
                    TrainLine.INFORMATION, new Parts(TrainLine.INFORMATION, 10.32),
                    TrainLine.POWER, new Parts(TrainLine.POWER, 10.96));
    private static final DustParticleOptions GREEN =
            new DustParticleOptions(new Vector3f(.09f, .91f, .19f), .33f);
    private static final DustParticleOptions RED =
            new DustParticleOptions(new Vector3f(1, .05f, .03f), .33f);

    private static void enter(Level level) {
        if (world == level) return;
        world = level;
        HELD.clear();
        MOVING.clear();
        pressed = false;
    }

    public static void receive(LinkMotion motion) {
        enter(Minecraft.getInstance().level);
        if (world == null) return;
        var view = new Motion(motion, world.getGameTime());
        if (motion.action() == LinkMotion.SELECT) HELD.put(motion.owner(), view);
        else {
            HELD.remove(motion.owner());
            if (motion.action() != LinkMotion.CANCEL) MOVING.put(motion.port(), view);
        }
    }

    static SocketHit aim(Minecraft mc, float partial) {
        var hit = SocketHit.pick(mc.player, partial);
        if (hit != null) return hit;
        if (mc.hitResult instanceof BlockHitResult block
                && block.getType() == HitResult.Type.BLOCK) {
            var pos = block.getBlockPos();
            var state = mc.level.getBlockState(pos);
            if (state.getBlock() instanceof EndFittingBlock)
                return SocketHit.fixed(
                        mc.level, pos, EndFittingBlock.aimed(state, pos, block.getLocation()), block.getLocation());
        }
        return null;
    }

    private static Motion selection(EndPort port) {
        for (var motion : HELD.values()) if (motion.event.port().equals(port.id())) return motion;
        return null;
    }

    static Component label(SocketHit socket) {
        var port = socket.port();
        var motion = selection(port);
        if (motion == null || port.mate() != null)
            return EndFittingBlock.status(port, socket.mate());
        String key =
                port.line().electrical()
                        ? "loose"
                        : motion.event.owner() == Minecraft.getInstance().player.getId()
                                ? "selected"
                                : "in_use";
        return EndFittingBlock.name(port)
                .copy()
                .append(Component.translatable("gui.kuayue.end_fitting." + key));
    }

    static void tick(ClientTickEvent.Post event) {
        var mc = Minecraft.getInstance();
        enter(mc.level);
        if (!mc.options.keyUse.isDown()) pressed = false;
        if (world == null || mc.player == null) return;
        if (!MOVING.isEmpty()) MOVING.values().removeIf(m -> world.getGameTime() - m.since > 16);
        if (HELD.isEmpty()) return;
        HELD.values()
                .removeIf(
                        m ->
                                world.getGameTime() - m.since > 600
                                        || !(world.getEntity(m.event.owner()) instanceof Player));
        var view = HELD.get(mc.player.getId());
        if (view == null || mc.screen != null) return;
        var src = view.source();
        if (src == null) return;
        var dst = aim(mc, 1);
        var start = src.outlet(1);
        if (dst == null || dst.port().id().equals(src.port().id())) {
            if (world.getGameTime() % 3 == 0)
                world.addParticle(GREEN, start.x, start.y, start.z, 0, .008, 0);
            return;
        }
        boolean correct =
                selection(dst.port()) == null
                        && src.fits(dst)
                        && src.port().line().equals(dst.port().line());
        var end = dst.outlet(1);
        var color = correct ? GREEN : RED;
        if ((world.getGameTime() & 1) != 0) return;
        for (int i = 0; i < 4; i++) {
            double t = (i + world.getGameTime() % 10 / 10d) / 4;
            var p = start.lerp(end, t).add(0, -.75 * t * (1 - t), 0);
            var puff = mc.particleEngine.createParticle(color, p.x, p.y, p.z, 0, .002, 0);
            if (puff != null) puff.setLifetime(5);
        }
    }

    static float progress(EndPort a, EndPort b, float partial) {
        var m = MOVING.get(a.id());
        if (m == null || m.event.action() != LinkMotion.JOIN) m = MOVING.get(b.id());
        return m == null || m.event.action() != LinkMotion.JOIN ? 1 : m.progress(partial, 10);
    }

    static boolean lid(
            PoseStack pose,
            MultiBufferSource buffers,
            EndPort port,
            boolean standalone,
            Direction out,
            float partial,
            int light) {
        if (!port.line().electrical() || port.mate() != null) return false;
        var m = MOVING.get(port.id());
        var parts = SOCKETS.get(port.line());
        if (parts == null) return false;
        boolean opening = m != null && m.event.action() == LinkMotion.OPEN;
        boolean closing = m != null && m.event.action() == LinkMotion.CLOSE;
        if (!port.exposed() && (standalone || !closing)) return false;
        var t = opening || closing ? m.progress(partial, 6) : 1;
        float angle = port.exposed() ? (opening ? t : 1) : 1 - t;
        orient(pose, out);
        if (!standalone) render(parts.base, pose, buffers, light);
        pose.translate(.5, parts.pivot, 13.5 / 16);
        pose.mulPose(Axis.XP.rotationDegrees(90 * angle));
        pose.translate(-.5, -parts.pivot, -13.5 / 16);
        render(parts.lid, pose, buffers, light);
        return true;
    }

    private static void render(
            PartialModel model, PoseStack pose, MultiBufferSource buffers, int light) {
        CachedBuffers.partial(model, Blocks.AIR.defaultBlockState())
                .light(light)
                .renderInto(pose, buffers.getBuffer(FlexibleLinkRenderer.METAL));
    }

    private static void orient(PoseStack pose, Direction out) {
        pose.translate(.5, .5, .5);
        pose.mulPose(Axis.YP.rotationDegrees(180 - out.toYRot()));
        pose.translate(-.5, -.5, -.5);
    }

    static boolean cables(PoseStack pose, MultiBufferSource buffers, Vec3 eye, float partial) {
        if (HELD.isEmpty() || world == null) return false;
        boolean drew = false;
        for (var m : HELD.values()) {
            if (!(world.getEntity(m.event.owner()) instanceof Player player)) continue;
            var hit = m.source();
            if (hit == null || hit.port().mate() != null) continue;
            var line = hit.port().line();
            var parts = SOCKETS.get(line);
            var flexible = FlexibleLinkRenderer.forLine(line);
            if (parts == null
                    || flexible == null
                    || !player.getMainHandItem().is(EndFittings.CABLE.get())) continue;
            var anchor = hit.outlet(partial);
            var hand = handPosition(player, partial);
            if (anchor.distanceToSqr(hand) > 64) continue;
            int light = LevelRenderer.getLightColor(world, player.blockPosition());
            var mount = hit.fitting();
            var out = mount.outward(hit.assembly());
            var corner =
                    mount.socket() == null
                            ? Vec3.atLowerCornerOf(mount.pos())
                            : mount.socket().origin(mount.pos(), out);
            var entity = hit.entity();
            var base =
                    (entity == null ? corner : entity.toGlobalVector(corner, partial))
                            .subtract(eye);
            double push = (1 - m.progress(partial, 5)) * .18;
            pose.pushPose();
            pose.translate(base.x, base.y, base.z);
            if (entity != null) VehicleEndRenderer.rotateCar(pose, entity, partial);
            orient(pose, out);
            pose.translate(0, 0, -push);
            render(parts.plug, pose, buffers, light);
            pose.popPose();
            var offset = Vec3.atLowerCornerOf(out.getNormal()).scale(push);
            anchor = anchor.add(entity == null ? offset : entity.applyRotation(offset, partial));
            flexible.toHand(
                    pose,
                    buffers,
                    anchor.subtract(eye),
                    hand.subtract(eye),
                    light,
                    player == Minecraft.getInstance().player
                            && Minecraft.getInstance().options.getCameraType().isFirstPerson());
            drew = true;
        }
        return drew;
    }

    private static Vec3 handPosition(Player player, float partial) {
        var mc = Minecraft.getInstance();
        var camera = mc.gameRenderer.getMainCamera();
        if (player == mc.player
                && camera.getEntity() == player
                && mc.options.getCameraType().isFirstPerson()) {
            int side = player.getMainArm() == HumanoidArm.RIGHT ? 1 : -1;
            return camera.getPosition()
                    .add(camera.getNearPlane().getPointOnPlane(side * .53f, -.53f).scale(11.5));
        }
        return player.getRopeHoldPosition(partial);
    }

    static void register() {
        net.neoforged.neoforge.common.NeoForge.EVENT_BUS.addListener(LinkPreview::tick);
    }

    private LinkPreview() {}
}
