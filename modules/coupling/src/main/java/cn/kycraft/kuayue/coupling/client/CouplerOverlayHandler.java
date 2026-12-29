package cn.kycraft.kuayue.coupling.client;

import cn.kycraft.kuayue.KuaYue;
import cn.kycraft.kuayue.coupling.attachment.SocketHit;
import cn.kycraft.kuayue.coupling.attachment.PortInteraction;
import cn.kycraft.kuayue.coupling.attachment.EndFittingBlock;
import cn.kycraft.kuayue.coupling.conductor.ConductorHelper;
import cn.kycraft.kuayue.coupling.network.CouplingInteractionValidator;
import com.mojang.blaze3d.vertex.PoseStack;
import com.simibubi.create.AllItems;
import com.simibubi.create.CreateClient;
import com.simibubi.create.content.trains.entity.Carriage;
import com.simibubi.create.content.trains.entity.CarriageContraption;
import com.simibubi.create.content.trains.entity.CarriageContraptionEntity;
import com.simibubi.create.content.trains.entity.Train;
import com.simibubi.create.foundation.gui.RemovedGuiUtils;
import com.simibubi.create.infrastructure.config.AllConfigs;
import com.simibubi.create.infrastructure.config.CClient;
import cn.kycraft.lattice.create.interaction.ContraptionInteractionShapes;
import net.createmod.catnip.gui.element.GuiGameElement;
import net.createmod.catnip.theme.Color;
import net.minecraft.ChatFormatting;
import net.minecraft.client.DeltaTracker;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.GameType;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.client.event.RegisterGuiLayersEvent;
import org.jetbrains.annotations.Nullable;

import java.util.List;
import java.util.Optional;

public final class CouplerOverlayHandler {

    public static final ResourceLocation OVERLAY_ID =
            ResourceLocation.fromNamespaceAndPath(KuaYue.MODID, "coupler_overlay");

    private static int hoverTicks = 0;

    public record AimedCouplerTarget(
            Train train,
            CarriageContraptionEntity entity,
            BlockPos localPos,
            boolean isLeading,
            boolean canDivide,
            int splitIndex
    ) {}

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

        if (SocketHit.pick(player, partialTick) != null) return null;
        double reach = player.blockInteractionRange() + 1.0;
        Vec3 origin = player.getEyePosition(partialTick);
        Vec3 target = origin.add(player.getViewVector(partialTick).scale(reach));
        BlockHitResult worldHit = mc.level.clip(new ClipContext(
                origin,
                target,
                ClipContext.Block.OUTLINE,
                ClipContext.Fluid.NONE,
                player
        ));
        if (worldHit.getType() != HitResult.Type.MISS) {
            target = worldHit.getLocation();
        }
        AABB searchBox = new AABB(origin, target).inflate(3.0);

        List<CarriageContraptionEntity> nearby = mc.level.getEntitiesOfClass(
                CarriageContraptionEntity.class,
                searchBox
        );

        CarriageContraptionEntity bestEntity = null;
        BlockPos bestPos = null;
        double bestDistSqr = Double.MAX_VALUE;

        for (CarriageContraptionEntity cce : nearby) {
            if (cce.isRemoved() || !(cce.getContraption() instanceof CarriageContraption cc)) {
                continue;
            }
            Vec3 localOrigin = cce.toLocalVector(origin, partialTick);
            Vec3 localTarget = cce.toLocalVector(target, partialTick);
            BlockHitResult nativeHit = CouplingInteractionValidator.clipContraptionBlocks(cc, localOrigin, localTarget);
            BlockHitResult picked = ContraptionInteractionShapes.pick(
                    cc,
                    mc.level,
                    localOrigin,
                    localTarget,
                    nativeHit
            );
            if (picked == null) {
                continue;
            }
            double distSqr = localOrigin.distanceToSqr(picked.getLocation());
            if (distSqr < bestDistSqr) {
                bestDistSqr = distSqr;
                bestEntity = cce;
                bestPos = picked.getBlockPos();
            }
        }

        if (bestEntity == null || bestPos == null || bestEntity.isRemoved()) {
            return null;
        }
        if (!(bestEntity.getContraption() instanceof CarriageContraption cc)) {
            return null;
        }
        // A moving rack, valve or cab must get the click before a train-wide split shortcut.
        if (cc.getInteractors().containsKey(bestPos)) return null;
        var targeted = cc.getBlocks().get(bestPos);
        if (targeted != null && targeted.state().getBlock() instanceof
                EndFittingBlock fitting && !fitting.line.mechanical())
            return null;
        Carriage carriage = bestEntity.getCarriage();
        if (carriage == null || carriage.train == null) {
            return null;
        }
        Train train = CreateClient.RAILWAYS.trains.get(carriage.train.id);
        if (train != carriage.train) {
            return null;
        }
        int carriageIndex = train.carriages.indexOf(carriage);
        if (carriageIndex < 0) {
            return null;
        }

        Direction assemblyDirection = cc.getAssemblyDirection();
        boolean isLeading = CouplingInteractionValidator.computeIsLeading(bestPos, assemblyDirection);
        boolean nearTargetEnd = CouplingInteractionValidator.isNearCouplerEnd(
                bestPos, assemblyDirection, cc, train, carriageIndex, isLeading
        );
        boolean canDivide = nearTargetEnd && ConductorHelper.canDivideTrain(train, carriageIndex, isLeading);
        int splitIndex = CouplingInteractionValidator.computeSplitIndex(carriageIndex, isLeading);

        return new AimedCouplerTarget(train, bestEntity, bestPos, isLeading, canDivide, splitIndex);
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
