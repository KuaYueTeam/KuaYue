package cn.kycraft.kuayue.coupling.client;

import cn.kycraft.kuayue.KuaYue;
import cn.kycraft.kuayue.coupling.conductor.ConductorHelper;
import com.simibubi.create.AllItems;
import com.simibubi.create.CreateClient;
import com.simibubi.create.content.trains.entity.CarriageContraption;
import com.simibubi.create.content.trains.entity.CarriageContraptionEntity;
import com.simibubi.create.content.trains.entity.Train;
import net.minecraft.client.DeltaTracker;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.client.event.RegisterGuiLayersEvent;
import org.jetbrains.annotations.Nullable;

import java.util.List;
import java.util.Optional;

public final class CouplerOverlayHandler {

    public static final ResourceLocation OVERLAY_ID =
            ResourceLocation.fromNamespaceAndPath(KuaYue.MODID, "coupler_overlay");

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

        double reach = player.blockInteractionRange() + 1.0;
        Vec3 origin = player.getEyePosition(partialTick);
        Vec3 target = origin.add(player.getViewVector(partialTick).scale(reach));
        AABB searchBox = new AABB(origin, target).inflate(3.0);

        List<CarriageContraptionEntity> nearby = mc.level.getEntitiesOfClass(
                CarriageContraptionEntity.class,
                searchBox
        );

        CarriageContraptionEntity bestEntity = null;
        BlockPos bestPos = null;
        double bestDistSqr = Double.MAX_VALUE;

        for (CarriageContraptionEntity cce : nearby) {
            if (!(cce.getContraption() instanceof CarriageContraption cc)) {
                continue;
            }
            Vec3 localOrigin = cce.toLocalVector(origin, partialTick);
            Vec3 localTarget = cce.toLocalVector(target, partialTick);
            for (BlockPos pos : cc.getBlocks().keySet()) {
                Optional<Vec3> clip = new AABB(pos).clip(localOrigin, localTarget);
                if (clip.isEmpty()) {
                    continue;
                }
                double distSqr = localOrigin.distanceToSqr(clip.get());
                if (distSqr < bestDistSqr) {
                    bestDistSqr = distSqr;
                    bestEntity = cce;
                    bestPos = pos;
                }
            }
        }

        if (bestEntity == null || bestPos == null) {
            return null;
        }
        if (!(bestEntity.getContraption() instanceof CarriageContraption cc)) {
            return null;
        }
        Train train = CreateClient.RAILWAYS.trains.get(bestEntity.trainId);
        if (train == null) {
            return null;
        }

        Direction assemblyDirection = cc.getAssemblyDirection();
        int coord = assemblyDirection.getAxis() == Direction.Axis.X ? bestPos.getX() : bestPos.getZ();
        boolean isLeading = coord * assemblyDirection.getAxisDirection().getStep() < 0;
        boolean canDivide = ConductorHelper.canDivideTrain(train, bestEntity.carriageIndex, isLeading);
        int splitIndex = isLeading ? bestEntity.carriageIndex - 1 : bestEntity.carriageIndex;

        return new AimedCouplerTarget(train, bestEntity, bestPos, isLeading, canDivide, splitIndex);
    }

    public static void render(GuiGraphics graphics, DeltaTracker deltaTracker) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.options.hideGui) {
            return;
        }
        AimedCouplerTarget aimed = findAimedTarget(mc, deltaTracker.getGameTimeDeltaPartialTick(true));
        if (aimed == null) {
            return;
        }
        Component label = Component.translatable(
                aimed.canDivide() ? "gui.kuayue.coupler.can_divide" : "gui.kuayue.coupler.cannot_divide"
        );
        int x = (graphics.guiWidth() - mc.font.width(label)) / 2;
        int y = graphics.guiHeight() / 2 + 16;
        graphics.drawString(mc.font, label, x, y, aimed.canDivide() ? 0x55FF55 : 0xFF5555, true);
    }
}
