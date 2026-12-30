package cn.kycraft.kuayue.interlocking.survey;

import cn.kycraft.kuayue.client.ui.WorkspaceViewport;

import com.mojang.blaze3d.platform.InputConstants;
import com.simibubi.create.content.trains.track.TrackBlockOutline;

import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.*;
import net.neoforged.neoforge.client.settings.KeyConflictContext;
import net.neoforged.neoforge.network.PacketDistributor;

import org.lwjgl.glfw.GLFW;

@EventBusSubscriber(modid = "kuayue", value = Dist.CLIENT)
public final class SurveyClient {
    public static final KeyMapping TOOL_KEY =
            new KeyMapping(
                    "测绘工具选择",
                    KeyConflictContext.IN_GAME,
                    InputConstants.Type.KEYSYM,
                    GLFW.GLFW_KEY_LEFT_ALT,
                    "跨越 · 测绘");
    static SurveyToolState state;
    private static long openedDialog;
    private static java.util.UUID viewing, heldDocument;
    private static final KeyMapping OPEN =
            new KeyMapping(
                    "打开测绘图",
                    KeyConflictContext.IN_GAME,
                    InputConstants.Type.KEYSYM,
                    GLFW.GLFW_KEY_M,
                    "跨越 · 测绘");
    private static boolean using;

    @EventBusSubscriber(modid = "kuayue", value = Dist.CLIENT, bus = EventBusSubscriber.Bus.MOD)
    public static final class Registration {
        @SubscribeEvent
        public static void keys(RegisterKeyMappingsEvent event) {
            event.register(TOOL_KEY);
            event.register(OPEN);
        }

        @SubscribeEvent
        public static void clientSetup(
                net.neoforged.fml.event.lifecycle.FMLClientSetupEvent event) {
            cn.kycraft.kuayue.spi.ui.ClientUiHooks.register(PaperMenu.class, PaperLayout::build);
            LineApproval.setClientOpener(LineApprovalScreen::open);
            BoundaryEditor.receive.bind(BoundaryClient::receive);
            SurveyToolState.setClientReceiver(SurveyClient::receive);
        }
    }

    static void receive(SurveyToolState next) {
        state = next;
    }

    public static boolean ownsToolboxKey(int key) {
        var mc = Minecraft.getInstance();
        return mc.player != null
                && SurveyPaper.isSheet(mc.player.getMainHandItem())
                && TOOL_KEY.getKey().getType() == InputConstants.Type.KEYSYM
                && TOOL_KEY.getKey().getValue() == key;
    }

    static boolean holding() {
        var p = Minecraft.getInstance().player;
        return p != null && SurveyPaper.isSheet(p.getMainHandItem());
    }

    static boolean current() {
        var p = Minecraft.getInstance().player;
        return holding()
                && state != null
                && state.document().equals(PaperArchive.id(p.getMainHandItem()));
    }

    static boolean toolDown() {
        var mc = Minecraft.getInstance();
        var key = TOOL_KEY.getKey();
        if (!mc.isWindowActive() || key.getValue() < 0) return false;
        return key.getType() == InputConstants.Type.MOUSE
                ? GLFW.glfwGetMouseButton(mc.getWindow().getWindow(), key.getValue())
                        == GLFW.GLFW_PRESS
                : InputConstants.isKeyDown(mc.getWindow().getWindow(), key.getValue());
    }

    @SubscribeEvent
    public static void tick(ClientTickEvent.Post event) {
        var mc = Minecraft.getInstance();
        var player = mc.player;
        var menu = player == null ? null : player.containerMenu;
        var held = holding() ? PaperArchive.id(player.getMainHandItem()) : null;
        if (!java.util.Objects.equals(held, heldDocument)) {
            heldDocument = held;
            openedDialog = 0;
            if (mc.screen instanceof SurveyDialog dialog && !dialog.owns(held)) mc.setScreen(null);
        }
        if (!mc.options.keyUse.isDown()) using = false;
        while (OPEN.consumeClick()) {
            if (mc.screen != null || !holding()) continue;
            if (held != null) choose(SurveyInput.Op.OPEN, 0);
            else
                player.displayClientMessage(
                        net.minecraft.network.chat.Component.literal("空白图纸 · 右键钢轨开始测绘"), true);
        }
        StockPreviewTransport.EDITOR.useSession(
                holding() && player.inventoryMenu == menu ? menu : null);
        if (mc.screen instanceof SurveyEditorScreen screen
                && (!screen.owns(held) || current() && !state.dialog().equals("editor")))
            mc.setScreen(null);
        PaperArchive.VIEW.useSession(
                menu instanceof com.lowdragmc.lowdraglib2.gui.holder.ModularUIContainerMenu ui
                                && ui.uiHolder instanceof PaperMenu
                        ? menu
                        : null);
        StockPreviewTransport.VIEW.useSession(
                player != null && holding() && mc.screen == null && menu == player.inventoryMenu
                        ? menu
                        : null);
        if (current()
                && !state.dialog().isEmpty()
                && state.dialogId() != openedDialog
                && mc.screen == null) {
            openedDialog = state.dialogId();
            mc.setScreen(
                    state.dialog().equals("editor")
                            ? new SurveyEditorScreen(held, openedDialog)
                            : new SurveyDialog(state));
        }
        var nextView =
                player != null && holding() && mc.screen == null
                        ? PaperArchive.id(player.getMainHandItem())
                        : null;
        if (!java.util.Objects.equals(nextView, viewing)) {
            viewing = nextView;
            if (nextView != null)
                PacketDistributor.sendToServer(
                        new SurveyInput(SurveyInput.Op.REFRESH, nextView, null, null, 0, "", 0));
        }
        StockOutline.tick();
    }

    @SubscribeEvent
    public static void logout(ClientPlayerNetworkEvent.LoggingOut event) {
        StockPreviewTransport.EDITOR.clear();
        PaperArchive.VIEW.clear();
        StockPreviewTransport.VIEW.clear();
        state = null;
        openedDialog = 0;
        viewing = null;
        heldDocument = null;
        using = false;
    }

    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public static void scroll(InputEvent.MouseScrollingEvent event) {
        if (Minecraft.getInstance().screen != null
                || !holding()
                || !toolDown()
                || event.getScrollDeltaY() == 0) return;
        event.setCanceled(true);
        choose(SurveyInput.Op.CYCLE, event.getScrollDeltaY() > 0 ? -1 : 1);
    }

    static void choose(SurveyInput.Op op, int step) {
        if (!holding()) return;
        var item = Minecraft.getInstance().player.getMainHandItem();
        var id = PaperArchive.id(item);
        if (id == null) return;
        PacketDistributor.sendToServer(new SurveyInput(op, id, null, null, step, "", 0));
    }

    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public static void useCurve(InputEvent.InteractionKeyMappingTriggered event) {
        if (!event.isUseItem() || !holding() || Minecraft.getInstance().screen != null) return;
        if (Minecraft.getInstance().hitResult instanceof BlockHitResult b
                && b.getType() == HitResult.Type.BLOCK
                && SurveyPaper.device(Minecraft.getInstance().level, b.getBlockPos())) return;
        event.setCanceled(true);
        event.setSwingHand(false);
        if (using) return;
        using = true;
        if (event.getHand() != InteractionHand.MAIN_HAND) return;
        var curve = TrackBlockOutline.result;
        var hit = Minecraft.getInstance().hitResult;
        var pos =
                curve != null
                        ? curve.blockEntity().getBlockPos()
                        : hit instanceof BlockHitResult b && hit.getType() == HitResult.Type.BLOCK
                                ? b.getBlockPos()
                                : null;
        var item = Minecraft.getInstance().player.getMainHandItem();
        PacketDistributor.sendToServer(
                new SurveyInput(
                        SurveyInput.Op.USE,
                        PaperArchive.id(item),
                        pos,
                        curve == null ? null : curve.loc(),
                        0,
                        "",
                        0));
    }

    @SubscribeEvent
    public static void overlay(RenderGuiEvent.Post event) {
        var mc = Minecraft.getInstance();
        if (!holding() || mc.screen != null || mc.options.hideGui) return;
        if (PaperArchive.id(mc.player.getMainHandItem()) == null)
            event.getGuiGraphics()
                    .drawCenteredString(
                            mc.font,
                            "空白图纸 · 右键钢轨开始测绘",
                            event.getGuiGraphics().guiWidth() / 2,
                            event.getGuiGraphics().guiHeight() - 90,
                            0xfff2e9bd);
        else if (current() && state.tool() == SurveyToolState.Tool.APPEND && !state.editing()) {
            var g = event.getGuiGraphics();
            g.drawCenteredString(
                    mc.font,
                    state.message().isEmpty() ? "右键钢轨开始测绘" : state.message(),
                    g.guiWidth() / 2,
                    g.guiHeight() - 105,
                    0xfff2e9bd);
        } else drawToolbar(event.getGuiGraphics(), false);
    }

    static void drawToolbar(net.minecraft.client.gui.GuiGraphics g, boolean mouse) {
        drawToolbar(g, mouse, current() ? state : null);
    }

    static void drawToolbar(
            net.minecraft.client.gui.GuiGraphics g, boolean mouse, SurveyToolState snapshot) {
        var mc = Minecraft.getInstance();
        var font = mc.font;
        boolean editing = snapshot != null && snapshot.editing();
        String[] labels = labels(snapshot);
        int selected =
                editing
                        ? SurveyToolState.actions(snapshot.tool()).indexOf(snapshot.action())
                        : snapshot != null ? SurveyToolState.tools().indexOf(snapshot.tool()) : 0;
        int total = java.util.Arrays.stream(labels).mapToInt(s -> font.width(s) + 16).sum();
        var screen = WorkspaceViewport.fit(g.guiWidth(), g.guiHeight(), mc.getWindow().getGuiScale());
        float scale = Math.min(screen.scale(), (g.guiWidth() - 12f) / total);
        g.pose().pushPose();
        g.pose().scale(scale, scale, 1);
        int w = (int) (g.guiWidth() / scale);
        int y = (int) ((g.guiHeight() - 64) / scale) - 46;
        int x = (w - total) / 2;
        if (snapshot != null)
            g.drawCenteredString(font, fit(snapshot.title(), w - 20), w / 2, y - 13, 0xffeeeeee);
        for (int i = 0; i < labels.length; i++) {
            int cell = font.width(labels[i]) + 16;
            g.fill(x, y, x + cell - 2, y + 20, i == selected ? 0xdd9b6c26 : 0xcc252a30);
            g.drawString(
                    font, labels[i], x + 7, y + 6, i == selected ? 0xffffe2a0 : 0xffd3d7dc, false);
            x += cell;
        }
        g.drawCenteredString(
                font,
                (editing
                                ? "右键 " + snapshot.action().title + " · "
                                : TOOL_KEY.getTranslatedKeyMessage().getString() + " + 滚轮切换 · ")
                        + OPEN.getTranslatedKeyMessage().getString()
                        + " 打开图纸",
                w / 2,
                y + 24,
                0xffdddddd);
        if (snapshot != null && !snapshot.message().isBlank())
            g.drawCenteredString(font, fit(snapshot.message(), w - 20), w / 2, y + 36, 0xffffdd88);
        g.pose().popPose();
    }

    static String fit(String text, int width) {
        var font = Minecraft.getInstance().font;
        return font.width(text) <= width
                ? text
                : font.plainSubstrByWidth(text, Math.max(0, width - font.width("…"))) + "…";
    }

    private static String[] labels(SurveyToolState snapshot) {
        return snapshot != null && snapshot.editing()
                ? SurveyToolState.actions(snapshot.tool()).stream()
                        .map(a -> a.title)
                        .toArray(String[]::new)
                : SurveyToolState.tools().stream().map(t -> t.title).toArray(String[]::new);
    }
}
