package cn.kycraft.kuayue.interlocking.survey;

import static cn.kycraft.kuayue.interlocking.survey.BoundaryEditor.*;

import com.simibubi.create.AllItems;
import com.simibubi.create.content.trains.track.*;

import net.createmod.catnip.outliner.Outliner;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.phys.*;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.*;
import net.neoforged.neoforge.network.PacketDistributor;

import java.util.*;

@EventBusSubscriber(modid = "kuayue", value = Dist.CLIENT)
public final class BoundaryClient {
    private static View view, offer;
    private static Aim last;

    private record Aim(BlockPos pos, BezierTrackPointLocation curve) {}

    static void receive(View next) {
        if (next.mode() == Mode.OFFER) {
            if (last != null && next.pos().equals(last.pos)) offer = next;
            return;
        }
        var mc = Minecraft.getInstance();
        view = next.mode() == Mode.CLOSED ? null : next;
        offer = null;
        last = null;
        if (next.mode() == Mode.LIST) {
            if (mc.screen instanceof Targets screen) screen.refresh();
            else mc.setScreen(new Targets());
        } else if (mc.screen instanceof Targets) mc.setScreen(null);
    }

    @SubscribeEvent
    public static void logout(ClientPlayerNetworkEvent.LoggingOut e) {
        view = offer = null;
        last = null;
    }

    private static Aim aim(Minecraft mc) {
        var curve = TrackBlockOutline.result;
        if (curve != null) return new Aim(curve.blockEntity().getBlockPos(), curve.loc());
        if (mc.hitResult instanceof BlockHitResult hit && hit.getType() == HitResult.Type.BLOCK)
            return new Aim(hit.getBlockPos(), null);
        return null;
    }

    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public static void use(InputEvent.InteractionKeyMappingTriggered e) {
        var mc = Minecraft.getInstance();
        if (!e.isUseItem()
                || e.getHand() != InteractionHand.MAIN_HAND
                || mc.player == null
                || mc.screen != null) return;
        var stack = mc.player.getMainHandItem();
        var here = aim(mc);
        if (here == null) return;
        if (stack.getItem() instanceof BoundarySignItem && here.curve != null) {
            e.setCanceled(true);
            PacketDistributor.sendToServer(new Request(Op.PICK, here.pos, here.curve, null));
        } else if (view != null && view.mode() == Mode.EDIT && AllItems.WRENCH.isIn(stack)) {
            if (mc.level.getBlockState(here.pos).getBlock() instanceof BoundarySign) return;
            e.setCanceled(true);
            if (offer != null && offer.token() != null && here.equals(last)) {
                PacketDistributor.sendToServer(
                        new Request(Op.APPLY, here.pos, here.curve, offer.token()));
                offer = null;
                last = null;
            }
        }
    }

    private static void link(Object id, Vec3 a, Vec3 b, int color) {
        var outline = Outliner.getInstance();
        var end = b.add(0, .29, 0);
        outline.showAABB(id, AABB.ofSize(end, .52, .56, .52)).colored(color).lineWidth(.055f);
        var delta = end.subtract(a);
        int count = Math.clamp((int) Math.ceil(delta.length() * 1.6), 1, 100);
        for (int i = 0; i < count; i++) {
            var start = a.add(delta.scale((double) i / count));
            if (Minecraft.getInstance().player.distanceToSqr(start) > 96 * 96) continue;
            outline.showLine(List.of(id, i), start, a.add(delta.scale((i + .58) / count)))
                    .colored(color)
                    .lineWidth(.038f);
        }
    }

    @SubscribeEvent
    public static void tick(ClientTickEvent.Post e) {
        var mc = Minecraft.getInstance();
        if (view == null
                || view.mode() != Mode.EDIT
                || mc.player == null
                || mc.screen != null
                || !AllItems.WRENCH.isIn(mc.player.getMainHandItem())) return;
        var start = view.pos().getCenter().add(0, .22, 0);
        for (var row : view.rows())
            link(row.id(), start, row.at(), row.missing() ? 0xFF6655 : 0x489CFF);
        var here = aim(mc);
        if (here != null && mc.level.getBlockState(here.pos).getBlock() instanceof BoundarySign)
            here = null;
        if (!Objects.equals(last, here)) {
            last = here;
            offer = null;
            if (here != null)
                PacketDistributor.sendToServer(new Request(Op.HOVER, here.pos, here.curve, null));
        }
        if (here == null || offer == null) return;
        var at = offer.rows().isEmpty() ? here.pos.getCenter() : offer.rows().getFirst().at();
        link("boundary-target", start, at, offer.color());
    }

    @SubscribeEvent
    public static void overlay(RenderGuiEvent.Post e) {
        var mc = Minecraft.getInstance();
        if (view == null
                || view.mode() != Mode.EDIT
                || mc.player == null
                || mc.screen != null
                || mc.options.hideGui
                || !AllItems.WRENCH.isIn(mc.player.getMainHandItem())) return;
        var g = e.getGuiGraphics();
        g.drawCenteredString(
                mc.font,
                offer == null ? "信号管界标 · " + view.rows().size() + " 处" : offer.hint(),
                g.guiWidth() / 2,
                g.guiHeight() / 2 + 20,
                offer == null ? 0xffffffff : 0xff000000 | offer.color());
    }

    private static final class Targets extends Screen {
        int page, rows;

        Targets() {
            super(Component.literal("信号管界标"));
        }

        @Override
        public boolean isPauseScreen() {
            return false;
        }

        @Override
        protected void init() {
            refresh();
        }

        void refresh() {
            clearWidgets();
            rows = Math.max(1, Math.min(9, (height - 84) / 22));
            page = Math.min(page, Math.max(0, (view.rows().size() - 1) / rows));
            int x = width / 2, y = (height - rows * 22) / 2;
            for (int i = 0; i < rows && i + page * rows < view.rows().size(); i++) {
                var row = view.rows().get(i + page * rows);
                addRenderableWidget(
                        Button.builder(
                                        Component.literal("解除"),
                                        b -> {
                                            b.active = false;
                                            PacketDistributor.sendToServer(
                                                    new Request(
                                                            Op.RELEASE,
                                                            view.pos(),
                                                            null,
                                                            row.id()));
                                        })
                                .bounds(x + 90, y + 22 * i, 42, 18)
                                .build());
            }
            if (page > 0)
                addRenderableWidget(
                        Button.builder(
                                        Component.literal("‹"),
                                        b -> {
                                            page--;
                                            refresh();
                                        })
                                .bounds(x - 132, y + 22 * rows + 4, 25, 18)
                                .build());
            if ((page + 1) * rows < view.rows().size())
                addRenderableWidget(
                        Button.builder(
                                        Component.literal("›"),
                                        b -> {
                                            page++;
                                            refresh();
                                        })
                                .bounds(x + 107, y + 22 * rows + 4, 25, 18)
                                .build());
            addRenderableWidget(
                    Button.builder(Component.literal("完成"), b -> onClose())
                            .bounds(x - 35, y + 22 * rows + 4, 70, 18)
                            .build());
        }

        @Override
        public void render(GuiGraphics g, int mouseX, int mouseY, float partial) {
            super.render(g, mouseX, mouseY, partial);
            int x = width / 2, y = (height - rows * 22) / 2;
            g.drawCenteredString(
                    font, "信号管界标 · " + view.rows().size() + " 处", x, y - 21, 0xffffffff);
            for (int i = 0; i < rows && i + page * rows < view.rows().size(); i++) {
                var row = view.rows().get(i + page * rows);
                String label =
                        (row.missing() ? "待重绑 " : "")
                                + font.plainSubstrByWidth(row.name(), 70)
                                + "  "
                                + BlockPos.containing(row.at()).toShortString();
                g.drawString(
                        font,
                        label,
                        x - 131,
                        y + 5 + i * 22,
                        row.missing() ? 0xffff8670 : 0xffeeeeee);
            }
        }

        @Override
        public void onClose() {
            if (view != null)
                PacketDistributor.sendToServer(new Request(Op.CLOSE, view.pos(), null, null));
            super.onClose();
        }
    }
}
