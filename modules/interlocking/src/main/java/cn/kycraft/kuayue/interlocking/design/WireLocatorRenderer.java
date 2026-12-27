package cn.kycraft.kuayue.interlocking.design;

import static cn.kycraft.kuayue.interlocking.design.WireClient.*;

import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.*;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.renderer.GameRenderer;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.*;
import net.neoforged.neoforge.client.gui.VanillaGuiLayers;

import org.joml.Vector4f;

@EventBusSubscriber(modid = "kuayue", value = Dist.CLIENT)
public final class WireLocatorRenderer {
    private static final int CYAN = 0xff53f6ea, CORAL = 0xffff8064, WHITE = 0xfff4f8fb;
    private static final int MUTED = 0xffa4b8c4, DARK = 0xdc0a141d;
    private static Vector4f plate;

    @SubscribeEvent
    public static void register(RegisterGuiLayersEvent event) {
        event.registerAboveAll(RelayEquipment.id("wire_locator"), (g, t) -> draw(g));
    }

    @SubscribeEvent
    public static void experience(RenderGuiLayerEvent.Pre event) {
        if (visible()
                && selected() != null
                && (event.getName().equals(VanillaGuiLayers.EXPERIENCE_BAR)
                        || event.getName().equals(VanillaGuiLayers.EXPERIENCE_LEVEL)))
            event.setCanceled(true);
    }

    private static int accent(WirePoint point) {
        return pliers() && point != null && point.manual() ? CORAL : CYAN;
    }

    private static WireBearing bearing(WirePoint peer) {
        var mc = Minecraft.getInstance();
        var camera = mc.gameRenderer.getMainCamera();
        var v = peer.destination().subtract(mc.player.position());
        return WireBearing.of(v.x, v.y, v.z, camera.getYRot());
    }

    private static String distance(WireBearing b) {
        int y = b.elevation();
        return b.distance()
                + " m"
                + (y == 0 ? "  同层" : (y > 0 ? "  ↑ " : "  ↓ ") + Math.abs(y) + " m");
    }

    private static String fit(Font f, String s, int max) {
        if (max <= 0) return "";
        return f.width(s) > max
                ? f.plainSubstrByWidth(s, Math.max(0, max - f.width("…"))) + "…"
                : s;
    }

    private static void draw(GuiGraphics g) {
        if (!visible()) return;
        var font = Minecraft.getInstance().font;
        var active = selected();
        int color = accent(active);
        int w = g.guiWidth(), h = g.guiHeight();
        var peers = view.peers();
        int n = peers.size(), index = peers.indexOf(active);
        if (!pinned) {
            int width = Math.clamp(w / 3, 136, 192);
            int count = Math.min(n, 5), start = Math.clamp(index - 2, 0, n - count);
            int x = 8, y = 10, bottom = y + 37 + count * 15;
            g.fill(x, y, x + width, bottom, DARK);
            g.fill(x, y, x + 2, y + 17, color);
            String counter = n == 0 ? "0" : (index + 1) + " / " + n;
            g.drawString(
                    font,
                    fit(font, view.source().name(), width - font.width(counter) - 20),
                    x + 7,
                    y + 5,
                    WHITE);
            g.drawString(font, counter, x + width - font.width(counter) - 6, y + 5, color);
            for (int i = 0; i < count; i++) {
                var peer = peers.get(start + i);
                int top = y + 18 + i * 15;
                boolean current = peer == active;
                if (current) {
                    g.fill(x, top, x + width, top + 15, (color & 0xffffff) | 0x33000000);
                    g.fill(x, top, x + 2, top + 15, color);
                }
                String mode = !activeLoaded(peer) ? "未核实" : peer.manual() ? "信号线" : "相邻自动";
                g.drawString(
                        font,
                        fit(font, peer.name(), width - 56),
                        x + 7,
                        top + 3,
                        current ? color : WHITE);
                g.drawString(
                        font,
                        mode,
                        x + width - 6 - font.width(mode),
                        top + 3,
                        current ? color : MUTED);
            }
            String hint = n == 0 ? "无连接" : (n > 1 ? "滚轮切换  " : "") + "潜行右击定位";
            g.drawString(font, hint, x + 7, bottom - 13, MUTED);
        }
        if (active == null) return;
        var b = bearing(active);
        if (plate != null
                && plate.w > .01f
                && Math.abs(plate.x) < plate.w
                && Math.abs(plate.y) < plate.w) {
            int x = Math.round((1 + plate.x / plate.w) * w / 2);
            int y = Math.round((1 - plate.y / plate.w) * h / 2);
            String label = fit(font, active.name() + "  ·  " + distance(b), Math.min(w / 2, 250));
            int half = font.width(label) / 2 + 6;
            int minX = half + 2, maxX = w - half - 2;
            int minY = 17, maxY = h - 44;
            if (minX <= maxX && minY <= maxY) {
                x = Math.clamp(x, minX, maxX);
                y = Math.clamp(y, minY, maxY);
                g.fill(x - half, y - 15, x + half, y, DARK);
                g.fill(x - half, y - 1, x + half, y, color);
                g.drawCenteredString(font, label, x, y - 12, WHITE);
            }
        }
        int mid = w / 2, y = h - 29;
        g.fill(mid - 91, y, mid + 91, y + 5, 0xff080e12);
        g.fill(mid - 90, y + 1, mid + 90, y + 4, 0xff34424b);
        for (int i = -4; i <= 4; i++) {
            int x = mid + i * 21;
            g.fill(x, y + 1, x + 1, y + 4, i == 0 ? WHITE : 0xff70818d);
        }
        for (var peer : peers) if (peer != active) marker(g, bearing(peer), mid, y, MUTED, 1);
        marker(g, b, mid, y, color, 3);
        String suffix = "   " + distance(b) + (activeLoaded(active) ? "" : "  未核实");
        String prefix = pinned ? "已锁定  " : "";
        String info =
                prefix
                        + fit(
                                font,
                                active.name(),
                                Math.min(160, w - font.width(prefix + suffix) - 20))
                        + suffix;
        // Leave the overlay message, held-item name and survival bars unobstructed.
        int textY = h - 99;
        String coords = active.pos().toShortString();
        int half = Math.max(font.width(info), font.width(coords)) / 2 + 7;
        g.fill(mid - half, textY - 4, mid + half, textY + 21, DARK);
        g.drawCenteredString(font, info, mid, textY, color);
        g.drawCenteredString(font, coords, mid, textY + 11, MUTED);
    }

    private static void marker(GuiGraphics g, WireBearing b, int mid, int y, int color, int r) {
        int x = mid + b.x(), cy = y + 2;
        for (int row = -r; row <= r; row++) {
            int span = r - Math.abs(row);
            int shift = b.arrow() * (r - 2 * Math.abs(row));
            if (b.arrow() != 0) span = 1;
            g.fill(
                    x + shift - span - 1,
                    cy + row - 1,
                    x + shift + span + 2,
                    cy + row + 2,
                    0xff091117);
        }
        for (int row = -r; row <= r; row++) {
            int span = b.arrow() != 0 ? 1 : r - Math.abs(row);
            int shift = b.arrow() * (r - 2 * Math.abs(row));
            g.fill(x + shift - span, cy + row, x + shift + span + 1, cy + row + 1, color);
        }
        if (b.elevation() != 0) {
            int v = cy - Integer.signum(b.elevation()) * (r + 2);
            g.fill(x - 1, v, x + 2, v + 1, color);
            v -= Integer.signum(b.elevation());
            g.fill(x, v, x + 1, v + 1, color);
        }
    }

    @SubscribeEvent
    public static void outline(RenderLevelStageEvent event) {
        if (event.getStage() != RenderLevelStageEvent.Stage.AFTER_PARTICLES) return;
        plate = null;
        if (!visible()) return;
        var eye = event.getCamera().getPosition();
        var active = selected();
        boolean activeVisible = activeLoaded(active);
        if (activeVisible) {
            var v = active.center().subtract(eye);
            double top = Math.max(active.pos().getY(), active.end().getY()) + 1.12 - eye.y;
            plate =
                    new Vector4f((float) v.x, (float) top, (float) v.z, 1)
                            .mul(event.getModelViewMatrix())
                            .mul(event.getProjectionMatrix());
        }
        if (pinned && !activeVisible) return;
        var shader = RenderSystem.getShader();
        RenderSystem.disableDepthTest();
        RenderSystem.depthMask(false);
        try {
            RenderSystem.setShader(GameRenderer::getPositionColorShader);
            var buf =
                    Tesselator.getInstance()
                            .begin(
                                    VertexFormat.Mode.DEBUG_LINES,
                                    DefaultVertexFormat.POSITION_COLOR);
            if (!pinned) box(buf, view.source(), eye, WHITE);
            if (activeVisible) box(buf, active, eye, accent(active));
            BufferUploader.drawWithShader(buf.buildOrThrow());
        } finally {
            RenderSystem.setShader(() -> shader);
            RenderSystem.depthMask(true);
            RenderSystem.enableDepthTest();
        }
    }

    private static void box(BufferBuilder buf, WirePoint point, Vec3 eye, int color) {
        AABB bounds = new AABB(point.pos()).minmax(new AABB(point.end()));
        var world = Minecraft.getInstance().level;
        if (point.pos().equals(point.end()) && world != null && world.hasChunkAt(point.pos())) {
            var shape = world.getBlockState(point.pos()).getShape(world, point.pos());
            if (!shape.isEmpty()) bounds = shape.bounds().move(point.pos());
        }
        var box = bounds.inflate(.012).move(-eye.x, -eye.y, -eye.z);
        for (int i = 0; i < 8; i++)
            for (int axis = 1; axis <= 4; axis *= 2) {
                if ((i & axis) != 0) continue;
                vertex(buf, box, i, color);
                vertex(buf, box, i | axis, color);
            }
    }

    private static void vertex(BufferBuilder buf, AABB box, int i, int color) {
        buf.addVertex(
                        (float) ((i & 1) == 0 ? box.minX : box.maxX),
                        (float) ((i & 2) == 0 ? box.minY : box.maxY),
                        (float) ((i & 4) == 0 ? box.minZ : box.maxZ))
                .setColor(color);
    }
}
