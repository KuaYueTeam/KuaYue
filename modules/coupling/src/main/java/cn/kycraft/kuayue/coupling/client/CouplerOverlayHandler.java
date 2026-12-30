package cn.kycraft.kuayue.coupling.client;

import cn.kycraft.kuayue.KuaYue;
import cn.kycraft.kuayue.coupling.attachment.PortInteraction;
import cn.kycraft.kuayue.coupling.conductor.ConductorHelper;
import cn.kycraft.kuayue.coupling.network.CouplingInteractionValidator;
import com.mojang.blaze3d.vertex.PoseStack;
import com.simibubi.create.AllItems;
import com.simibubi.create.CreateClient;
import com.simibubi.create.content.trains.entity.Train;
import com.simibubi.create.foundation.gui.RemovedGuiUtils;
import com.simibubi.create.infrastructure.config.AllConfigs;
import com.simibubi.create.infrastructure.config.CClient;
import net.createmod.catnip.gui.element.GuiGameElement;
import net.createmod.catnip.theme.Color;
import net.minecraft.ChatFormatting;
import net.minecraft.client.DeltaTracker;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.GameType;
import net.neoforged.neoforge.client.event.RegisterGuiLayersEvent;
import org.jetbrains.annotations.Nullable;

import java.util.List;

public final class CouplerOverlayHandler {

    public static final ResourceLocation OVERLAY_ID =
            ResourceLocation.fromNamespaceAndPath(KuaYue.MODID, "coupler_overlay");

    private static int hoverTicks = 0;

    /** The height control and the split operation both refer to this zero-based train position. */
    public record AimedCouplerTarget(Train train, int carriageIndex, boolean canDivide, int splitIndex) {}

    private CouplerOverlayHandler() {}

    public static void registerGuiLayers(RegisterGuiLayersEvent event) {
        event.registerAboveAll(OVERLAY_ID, CouplerOverlayHandler::render);
    }

    public static @Nullable AimedCouplerTarget findAimedTarget(Minecraft mc, float partialTick) {
        Player player = mc.player;
        if (player == null || mc.level == null) {
            return null;
        }
        if (!AllItems.WRENCH.isIn(player.getMainHandItem())) {
            return null;
        }

        var hit = CouplingInteractionValidator.findAimedCarriage(player, partialTick);
        if (hit == null) return null;
        Train train = CreateClient.RAILWAYS.trains.get(hit.trainId());
        if (train == null) return null;
        boolean leading = CouplingInteractionValidator.computeIsLeading(hit.localPos(), hit.assemblyDirection());
        return new AimedCouplerTarget(train, hit.carriageIndex(),
                hit.nearTargetEnd() && ConductorHelper.canDivideTrain(train, hit.carriageIndex(), leading),
                CouplingInteractionValidator.computeSplitIndex(hit.carriageIndex(), leading));
    }

    public static void render(GuiGraphics graphics, DeltaTracker deltaTracker) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.options.hideGui || mc.gameMode == null || mc.gameMode.getPlayerMode() == GameType.SPECTATOR) {
            hoverTicks = 0;
            return;
        }
        float partialTicks = deltaTracker.getGameTimeDeltaPartialTick(true);
        if (PortInteraction.accepts(mc.player.getMainHandItem())) {
            var socket = LinkPreview.aim(mc, partialTicks);
            if (socket != null) {
                graphics.drawCenteredString(mc.font, LinkPreview.label(socket),
                        graphics.guiWidth()/2, graphics.guiHeight()/2 + 14, 0xffffff);
            }
            hoverTicks = 0;
            return;
        }
        AimedCouplerTarget aimed = findAimedTarget(mc, partialTicks);
        if (aimed == null || aimed.train().derailed) {
            hoverTicks = 0;
            return;
        }
        hoverTicks++;

        Component label = Component.literal("    ").append(
                Component.translatable(
                        aimed.canDivide() ? "gui.kuayue.coupler.can_divide" : "gui.kuayue.coupler.cannot_divide"
                ).withStyle(aimed.canDivide() ? ChatFormatting.GREEN : ChatFormatting.RED)
        );
        Component heightHint = Component.literal("    ").append(
                Component.translatable("gui.kuayue.carriage_height.hint").withStyle(ChatFormatting.GRAY)
        );

        int width = graphics.guiWidth();
        int height = graphics.guiHeight();
        CClient cfg = AllConfigs.client();
        int maxTextWidth = Math.max(mc.font.width(label), mc.font.width(heightHint));
        int posX = Math.min(width / 2 + cfg.overlayOffsetX.get(), width - maxTextWidth - 20);
        int posY = Math.min(height / 2 + cfg.overlayOffsetY.get(), height - 38);

        float fade = Mth.clamp((hoverTicks + partialTicks) / 24f, 0f, 1f);
        boolean useCustom = cfg.overlayCustomColor.get();
        Color colorBackground = useCustom
                ? new Color(cfg.overlayBackgroundColor.get())
                : new Color(0xF0100010).scaleAlpha(0.75f);
        Color colorBorderTop = useCustom
                ? new Color(cfg.overlayBorderColorTop.get())
                : new Color(0x505000FF);
        Color colorBorderBot = useCustom
                ? new Color(cfg.overlayBorderColorBot.get())
                : new Color(0x5028007F);

        if (fade < 1f) {
            colorBackground.scaleAlpha(fade);
            colorBorderTop.scaleAlpha(fade);
            colorBorderBot.scaleAlpha(fade);
        }

        PoseStack poseStack = graphics.pose();
        poseStack.pushPose();
        RemovedGuiUtils.drawHoveringText(
                graphics,
                List.of(label, heightHint),
                posX,
                posY,
                width,
                height,
                -1,
                colorBackground.getRGB(),
                colorBorderTop.getRGB(),
                colorBorderBot.getRGB(),
                mc.font
        );
        GuiGameElement.of(AllItems.WRENCH.asStack())
                .at(posX + 10, posY - 16, 450)
                .render(graphics);
        poseStack.popPose();
    }
}
