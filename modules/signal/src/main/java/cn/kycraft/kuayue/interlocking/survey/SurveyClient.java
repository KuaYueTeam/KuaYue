package cn.kycraft.kuayue.interlocking.survey;

import com.mojang.blaze3d.platform.InputConstants;
import com.simibubi.create.content.trains.track.ITrackBlock;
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
    private static boolean viewSelected;
    private static SurveyToolState state;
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

    private static boolean overRail() {
        var mc = Minecraft.getInstance();
        return mc.screen == null && mc.level != null && holding()
                && (TrackBlockOutline.result != null
                        || mc.hitResult instanceof BlockHitResult hit && hit.getType() == HitResult.Type.BLOCK
                        && mc.level.getBlockState(hit.getBlockPos()).getBlock() instanceof ITrackBlock);
    }

    /** While holding a sheet, Alt either opens it directly or offers rail capture. */
    public static boolean ownsToolboxKey(int key) {
        return TOOL_KEY.getKey().getType() == InputConstants.Type.KEYSYM
                && TOOL_KEY.getKey().getValue() == key && holding();
    }

    private static boolean captureMenu() {
        return current() && state.canAppend() && toolDown() && overRail();
    }

    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public static void scroll(InputEvent.MouseScrollingEvent event) {
        if (event.getScrollDeltaY() == 0 || !captureMenu()) return;
        viewSelected = !viewSelected;
        event.setCanceled(true);
    }

    @SubscribeEvent
    public static void tick(ClientTickEvent.Post event) {
        var mc = Minecraft.getInstance();
        var player = mc.player;
        var menu = player == null ? null : player.containerMenu;
        var held = holding() ? PaperArchive.id(player.getMainHandItem()) : null;
        if (!java.util.Objects.equals(held, heldDocument)) {
            viewSelected = false;
            heldDocument = held;
            openedDialog = 0;
        }
        if (!captureMenu()) viewSelected = false;
        if (!mc.options.keyUse.isDown()) using = false;
        // Only the initial key press opens a drawing. Moving off a rail dismisses the menu.
        boolean open = false;
        while (TOOL_KEY.consumeClick()) {
            if (holding() && !overRail()) open = true;
        }
        while (OPEN.consumeClick()) open = true;
        if (open && mc.screen == null && holding() && mc.isWindowActive()) {
            if (held != null) PacketDistributor.sendToServer(
                    new SurveyInput(SurveyInput.Op.OPEN, held, null, null, 0, "", 0));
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
                && state.dialog().equals("editor")
                && state.dialogId() != openedDialog
                && mc.screen == null) {
            openedDialog = state.dialogId();
            mc.setScreen(new SurveyEditorScreen(held, openedDialog));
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
        viewSelected = false;
        using = false;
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
                        captureMenu() && !viewSelected ? SurveyInput.APPEND : 0,
                        "",
                        0));
    }

    @SubscribeEvent
    public static void overlay(RenderGuiEvent.Post event) {
        var mc = Minecraft.getInstance();
        if (!holding() || mc.screen != null || mc.options.hideGui) return;
        var g = event.getGuiGraphics();
        String hint;
        if (captureMenu()) {
            int x = g.guiWidth() / 2, y = g.guiHeight() - 101;
            for (int i = 0; i < 2; i++) {
                boolean selected = viewSelected == (i == 1);
                int left = x - 69 + i * 70;
                g.fill(left, y, left + 68, y + 20, selected ? 0xff296990 : 0xdd252a30);
                g.drawCenteredString(mc.font, i == 0 ? "追加测绘" : "查看图纸", left + 34, y + 6,
                        selected ? 0xffffffff : 0xffc4cbd5);
            }
            g.drawCenteredString(mc.font, "滚轮切换 · 右键选取 · 松开返回", x, y + 24, 0xffeeeeee);
            return;
        }
        if (PaperArchive.id(mc.player.getMainHandItem()) == null) hint = "空白图纸 · 右键钢轨开始测绘";
        else if (current() && state.tool() == SurveyToolState.Tool.APPEND && !state.editing())
            hint = state.message() + " · " + OPEN.getTranslatedKeyMessage().getString() + " 返回图纸";
        else if (current() && !state.message().isBlank()) hint = state.message();
        else if (current() && state.canAppend() && overRail())
            hint = "右键打开图纸 · 按住 " + TOOL_KEY.getTranslatedKeyMessage().getString() + " 追加测绘";
        else return;
        g.drawCenteredString(mc.font, mc.font.plainSubstrByWidth(hint, g.guiWidth() - 12),
                g.guiWidth() / 2, g.guiHeight() - 90, 0xfff2e9bd);
    }
}
