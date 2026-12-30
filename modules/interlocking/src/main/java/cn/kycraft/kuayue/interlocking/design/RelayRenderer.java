package cn.kycraft.kuayue.interlocking.design;

import cn.kycraft.kuayue.dispatch.client.StationMonitorClient;
import cn.kycraft.kuayue.interlocking.signal.SignalFlash;

import com.mojang.blaze3d.vertex.*;
import com.mojang.math.Axis;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.renderer.*;
import net.minecraft.client.renderer.blockentity.BlockEntityRenderer;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.EntityRenderersEvent;

@EventBusSubscriber(modid = "kuayue", value = Dist.CLIENT)
public final class RelayRenderer implements BlockEntityRenderer<RelayTile> {
    @SubscribeEvent
    public static void register(EntityRenderersEvent.RegisterRenderers e) {
        e.registerBlockEntityRenderer(RelayEquipment.tile, c -> new RelayRenderer());
    }

    @SubscribeEvent
    public static void onClientSetup(net.neoforged.fml.event.lifecycle.FMLClientSetupEvent e) {
        cn.kycraft.kuayue.spi.ui.ClientUiHooks.register(
                DesignMenu.class, (menu, player) -> InterlockingWorkbench.open(player));
        cn.kycraft.kuayue.spi.ui.ClientUiHooks.register(
                RelayMenu.class, (menu, player) -> RelayDrawing.build(player));
        cn.kycraft.kuayue.spi.ui.ClientUiHooks.register(
                CbiPlanMenu.class, (menu, player) -> PlanPicker.build(player));
        StationMonitorClient.registerView(CbiOperatorScreen::monitor);
        StationMonitorClient.registerSurface(CbiOperatorScreen::embedded);
        cn.kycraft.kuayue.spi.ui.ClientUiHooks.register(
                CbiOperatorMenu.class, (menu, player) -> CbiOperatorScreen.build(player));
    }

    private static final ResourceLocation WHITE =
            ResourceLocation.withDefaultNamespace("textures/block/white_concrete.png");
    private static final ResourceLocation DETAILS =
            RelayEquipment.id("textures/block/relay_rack_detail.png");
    private static final RenderType RELAY = RenderType.entityCutoutNoCull(DETAILS);
    private static final int[] HUES = {0xf8f6ec, 0x15ac61, 0xfbc82d, 0xcd2e1b};

    private static final int[] LIT_HUES = {0xffffff, 0x53ff93, 0xfff24c, 0xff5440};

    @Override
    public void render(
            RelayTile tile,
            float time,
            PoseStack pose,
            MultiBufferSource buffers,
            int light,
            int overlay) {
        var state = tile.getBlockState();
        if (!(state.getBlock() instanceof RelayEquipment.Cabinet block)) return;
        var face = tile.face;
        pose.pushPose();
        pose.translate(.5, 0, .5);
        pose.mulPose(
                Axis.YP.rotationDegrees(
                        -state.getValue(BlockStateProperties.HORIZONTAL_FACING).toYRot()));
        pose.translate(-.5, 0, -.5);
        var draw = new Geometry(pose, buffers, light);
        switch (block.kind) {
            case RACK -> {
                if (face != null) draw.rack(face);
            }
            case FRAME -> draw.frame(face);
            case DESK -> {
                pose.translate(0, 0, PanelSurface.FRONT);
                draw.console(face, tile.getLevel().getGameTime());
            }
        }
        pose.popPose();
    }

    /** Front-facing sheets share a batch. Only the cover and the cap need side walls. */
    private record Geometry(PoseStack pose, MultiBufferSource buffers, int light) {
        void vertex(VertexConsumer v, double x, double y, double z, int color, int power) {
            v.addVertex(pose.last().pose(), (float) x, (float) y, (float) z)
                    .setColor(color)
                    .setUv(.5f, .5f)
                    .setOverlay(OverlayTexture.NO_OVERLAY)
                    .setLight(power)
                    .setNormal(pose.last(), 0, 0, 1);
        }

        void plane(double x, double y, double z, double w, double h, int color) {
            quad(x, y, z, x + w, y, z, 0, h, 0, color, light);
        }

        void quad(
                double a,
                double b,
                double c,
                double d,
                double e,
                double f,
                double x,
                double y,
                double z,
                int color,
                int power) {
            boolean glass = (color >>> 24) != 0;
            var v =
                    buffers.getBuffer(
                            glass
                                    ? RenderType.entityTranslucent(WHITE)
                                    : RenderType.entityCutoutNoCull(WHITE));
            if (!glass) color |= 0xff000000;
            vertex(v, a, b, c, color, power);
            vertex(v, d, e, f, color, power);
            vertex(v, d + x, e + y, f + z, color, power);
            vertex(v, a + x, b + y, c + z, color, power);
        }

        void text(String label, double x, double y, double z, double h, double max, int color) {
            var font = Minecraft.getInstance().font;
            double k = Math.min(h / 8, max / Math.max(1, font.width(label)));
            pose.pushPose();
            pose.translate(x, y, z);
            pose.scale((float) k, (float) -k, (float) k);
            font.drawInBatch(
                    label,
                    -font.width(label) / 2f,
                    -4,
                    color | 0xff000000,
                    false,
                    pose.last().pose(),
                    buffers,
                    Font.DisplayMode.NORMAL,
                    0,
                    light);
            pose.popPose();
        }

        void detail(int tile, double x, double y, double z, double w, double h, int power) {
            var v = buffers.getBuffer(RELAY);
            float u = (tile % 4) * .25f, t = (tile / 4) * .5f;
            tex(v, x - w / 2, y - h / 2, z, u, t + .5f, power);
            tex(v, x + w / 2, y - h / 2, z, u + .25f, t + .5f, power);
            tex(v, x + w / 2, y + h / 2, z, u + .25f, t, power);
            tex(v, x - w / 2, y + h / 2, z, u, t, power);
        }

        void tex(VertexConsumer v, double x, double y, double z, float u, float t, int power) {
            v.addVertex(pose.last().pose(), (float) x, (float) y, (float) z)
                    .setColor(0xffffffff)
                    .setUv(u, t)
                    .setOverlay(OverlayTexture.NO_OVERLAY)
                    .setLight(power);
            // Write depth on the LED pixels so rear glass can't tint them a second time.
            if (power == LightTexture.FULL_BRIGHT) v.setNormal(0, 1, 0);
            else v.setNormal(pose.last(), 0, 0, 1);
        }

        double center(RelayTile.Hole s) {
            return (s.x() + .5) / RelayPlan.PER_BLOCK;
        }

        void rack(RelayTile.Face face) {
            for (int i = 0; i < RelayPlan.LAYERS; i++) {
                double y = .08 + i * .26 - face.y();
                if (y + .13 < 0 || y + .13 >= 1) continue;
                plane(.01, y, .811, .98, .022, 0x929aa0);
                quad(.01, y + .022, .811, .99, y + .022, .811, 0, 0, .18, 0x768695, light);
            }
            if (face.y() == 2) {
                plane(.015, .69, .794, .97, .265, 0xa4aeb1);
                for (int i = 0; i < 14; i++)
                    plane(.035 + i * .068, .724, .81, .052, .113, 0x373e42);
                if (face.x() == 0) text(face.name(), .26, .898, .815, .074, .4, 0x111c27);
            }
            // Batch the cutouts together. One comb per sheet, four contact sets behind one cover.
            double w = .090, h = .21;
            for (var s : face.sockets()) {
                double x = center(s), y = .21 + s.y() * .26 - face.y();
                detail(0, x, y, .808, .133, .216, light);
                if (s.status() == 0) continue;
                boolean picked = s.status() == 2;
                detail(1, x, y, .825, w, h, light);
                double cy = y + .005;
                detail(2, x, cy, .958, .082, .106, light); // NC
                detail(3, x, cy, .960, .082, .106, light); // NO
                detail(4, x, cy + (picked ? -.007 : .007), .962, .082, .106, light); // common
                detail(picked ? 6 : 5, x, y, .981, w, h, LightTexture.FULL_BRIGHT);
                detail(7, x, y, .988, w, h, light);
            }
            for (var s : face.sockets()) {
                if (s.status() == 0) continue;
                double x = center(s), y = .21 + s.y() * .26 - face.y();
                plane(x - w / 2, y - h / 2, .985, w, h, 0x3836a3ff);
                quad(
                        x - w / 2,
                        y - h / 2,
                        .825,
                        x - w / 2,
                        y - h / 2,
                        .985,
                        0,
                        h,
                        0,
                        0x832069b7,
                        light);
                quad(
                        x + w / 2,
                        y - h / 2,
                        .825,
                        x + w / 2,
                        y - h / 2,
                        .985,
                        0,
                        h,
                        0,
                        0x832069b7,
                        light);
                quad(
                        x - w / 2,
                        y + h / 2,
                        .825,
                        x + w / 2,
                        y + h / 2,
                        .825,
                        0,
                        0,
                        .16,
                        0x9054adff,
                        light);
            }
            for (var s : face.sockets()) {
                double x = center(s), y = .21 + s.y() * .26 - face.y();
                if (s.status() == 0) text(s.label(), x, y - .056, .814, .024, .084, 0xd3d9d9);
                else text(s.label(), x, y - .071, .992, .024, .069, 0x12293b);
            }
        }

        void frame(RelayTile.Face face) {
            plane(.02, 0, .766, .96, 1, 0x789792);
            for (int i = 0; i < 3; i++) {
                double x = .051 + i * .31;
                plane(x, 0, .80, .267, 1, 0x182126);
                for (int j = 0; j < 9; j++) {
                    double y = .013 + j * .111;
                    plane(x + .003, y, .812, .261, .10, 0x394246);
                    for (int n = 0; n < 2; n++) {
                        double u = x + .025 + n * .143;
                        plane(u, y + .01, .83, .072, .074, 0x9aa2a2);
                        plane(u + .009, y + .02, .85, .054, .053, 0xe8e5cc);
                        plane(u + .012, y + .043, .853, .049, .009, 0x41474a);
                    }
                }
                if (face == null || face.y() == 2) {
                    plane(x - .004, .694, .904, .271, .30, 0x2b3538);
                    plane(x + .009, .731, .92, .247, .21, 0x151c21);
                    plane(x + .037, .847, .93, .073, .063, 0xfff3d7);
                    plane(x + .177, .854, .93, .038, .038, 0x30c278);
                    plane(x + .038, .748, .93, .19, .065, 0xfaf6ea);
                    text(
                            face == null ? "XT" : "" + (face.x() * 3 + i + 1),
                            x + .132,
                            .781,
                            .935,
                            .044,
                            .162,
                            0x1e3235);
                }
            }
            for (int i = 0; i < 3; i++) {
                double y = .071 + .28 * i;
                int shade = new int[] {0xd97a49, 0x339bcc, 0x37aaa2}[i];
                quad(.014, y, .95, .985, y, .95, 0, .033, .012, shade, light);
                quad(.014, y + .033, .962, .985, y + .033, .962, 0, .018, -.012, 0xc9d6be, light);
                for (int j = 0; j < 6; j++)
                    plane(.048 + j * .163, y - .006, .965, .013, .065, 0xf7f3da);
            }
        }

        void console(RelayTile.Face face, long now) {
            boolean flash = SignalFlash.lit(now);
            plane(0, 0, .001, 1, 1, 0xe3e1db);
            // Center the complete drawing, so the seams continue across block boundaries.
            double left = face == null ? 0 : face.surface().left();
            double top = face == null ? 0 : face.surface().top();
            for (double x = left - Math.floor(left / PanelSurface.DX) * PanelSurface.DX;
                    x < 1;
                    x += PanelSurface.DX) plane(x, 0, .002, .001, 1, 0xb0afae);
            for (double y = top - Math.floor(top / PanelSurface.DY) * PanelSurface.DY;
                    y < 1;
                    y += PanelSurface.DY) plane(0, 1 - y, .002, 1, .001, 0xb0afae);
            if (face == null) return;
            for (var t : face.traces()) {
                double len = Math.hypot(t.u(), t.v());
                pose.pushPose();
                pose.translate(t.x(), 1 - t.y(), 0);
                pose.mulPose(Axis.ZP.rotation((float) Math.atan2(-t.v(), t.u())));
                plane(-len / 2 - .001, -.0055, .003, len + .002, .011, 0x222122);
                if (!t.arc()) {
                    double w = len * .68;
                    plane(-w / 2 - .001, -.0035, .004, w + .002, .007, 0x6b6b68);
                    quad(-w / 2, .0035, .004, w / 2, .0035, .004, 0, .0015, .0015, 0x444345, light);
                    boolean lit = t.glow() != 0 && (t.glow() % 2 == 1 || flash);
                    quad(
                            -w / 2,
                            -.0025,
                            .0045,
                            w / 2,
                            -.0025,
                            .0045,
                            0,
                            .005,
                            0,
                            lit ? t.glow() >= 3 ? 0xff3428 : 0xffffee : 0xd4d2c6,
                            lit ? LightTexture.FULL_BRIGHT : light);
                }
                pose.popPose();
            }
            for (var cap : face.caps()) {
                if (cap.post() != 0) {
                    double x = cap.x(), y = 1 - cap.y(), base = x + cap.post();
                    double half = .7 / PanelSurface.MM, tip = 3.8 / PanelSurface.MM;
                    plane(
                            Math.min(x, base),
                            y - half,
                            .003,
                            Math.abs(cap.post()),
                            2 * half,
                            0x222122);
                    plane(base - half, y - tip, .0032, 2 * half, 2 * tip, 0x222122);
                }
                boolean lit = ButtonFlash.lit(cap.glow(), now, cap.start());
                double h = cap.button() ? cap.down() ? .006 : .019 : .0035;
                disk(
                        cap.x(),
                        1 - cap.y(),
                        .004,
                        cap.r() * (cap.button() ? 1.17 : 1.38),
                        .004,
                        0x343236,
                        light);
                disk(
                        cap.x(),
                        1 - cap.y(),
                        .008,
                        cap.r(),
                        h,
                        lit ? LIT_HUES[cap.hue()] : cap.button() ? HUES[cap.hue()] : 0x9f9c8b,
                        lit ? LightTexture.FULL_BRIGHT : light);
                if (cap.sealed()) {
                    double r = cap.r(), y = 1 - cap.y();
                    plane(cap.x() - 1.25 * r, y - .09 * r, .009 + h, 2.5 * r, .18 * r, 0xbebbb3);
                    disk(cap.x() + .78 * r, y, .0095 + h, .48 * r, .002, 0x696866, light);
                    disk(cap.x() + .78 * r, y, .012 + h, .29 * r, .001, 0xb8b5ac, light);
                }
            }
            for (var l : face.labels())
                text(
                        l.label(),
                        l.x(),
                        1 - l.y(),
                        .009,
                        Math.min(.022, (double) l.size() / PanelSurface.MM),
                        .225,
                        0x151617);
        }

        void disk(double x, double y, double z, double r, double h, int color, int power) {
            for (int i = 0; i < 10; i++) {
                double a = i * Math.PI / 5, b = (i + 1) * Math.PI / 5;
                double x1 = x + r * Math.cos(a),
                        y1 = y + r * Math.sin(a),
                        x2 = x + r * Math.cos(b),
                        y2 = y + r * Math.sin(b);
                quad(x1, y1, z, x2, y2, z, 0, 0, h, (color >> 1) & 0x7f7f7f, light);
                var v = buffers.getBuffer(RenderType.entityCutoutNoCull(WHITE));
                int c = color | 0xff000000;
                vertex(v, x1, y1, z + h, c, power);
                vertex(v, x2, y2, z + h, c, power);
                vertex(v, x, y, z + h, c, power);
                vertex(v, x, y, z + h, c, power);
            }
        }
    }
}
