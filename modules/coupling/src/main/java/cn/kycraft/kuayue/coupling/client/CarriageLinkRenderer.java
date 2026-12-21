package cn.kycraft.kuayue.coupling.client;

import cn.kycraft.kuayue.coupling.attachment.*;
import cn.kycraft.kuayue.coupling.device.CouplingDeviceSystem;

import com.mojang.blaze3d.vertex.*;
import com.simibubi.create.content.trains.entity.CarriageContraption;
import com.simibubi.create.content.trains.entity.CarriageContraptionEntity;

import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.*;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.phys.*;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.RenderLevelStageEvent;

/** Each car draws its own integrated sockets. Only the trailing end draws the shared span. */
@EventBusSubscriber(modid = "kuayue", value = Dist.CLIENT)
public final class CarriageLinkRenderer {
    static final RenderType SPAN =
            RenderType.entityCutoutNoCull(
                    ResourceLocation.withDefaultNamespace("textures/block/white_concrete.png"));

    private CarriageLinkRenderer() {}

    @SubscribeEvent
    public static void render(RenderLevelStageEvent event) {
        if (event.getStage() != RenderLevelStageEvent.Stage.AFTER_BLOCK_ENTITIES) return;
        var mc = Minecraft.getInstance();
        if (mc.level == null) return;
        var eye = event.getCamera().getPosition();
        var buffers = mc.renderBuffers().bufferSource();
        var partial = event.getPartialTick().getGameTimeDeltaPartialTick(false);
        boolean drewLinks = LinkPreview.cables(event.getPoseStack(), buffers, eye, partial);
        boolean drewHoses = drewLinks;
        for (var entity :
                mc.level.getEntitiesOfClass(
                        CarriageContraptionEntity.class, new AABB(eye, eye).inflate(72))) {
            if (!(entity.getContraption() instanceof CarriageContraption car)
                    || entity.trainId == null) continue;
            var carriage = entity.getCarriage();
            if (carriage == null || carriage.train == null) continue;
            var train = carriage.train;
            var system = CouplingDeviceSystem.get(train);
            int i = entity.carriageIndex;
            if (i < 0 || i >= train.carriages.size() || train.carriages.get(i) != carriage)
                i = train.carriages.indexOf(carriage);
            if (system == null
                    || i < 0
                    || i >= system.getCarriages().size()
                    || i >= train.carriages.size()) continue;
            var local = system.getCarriages().get(i).ports;
            if (local.all().isEmpty()) continue;
            int light = LevelRenderer.getLightColor(mc.level, entity.blockPosition());
            drewHoses |=
                    VehicleEndRenderer.mounted(
                            entity,
                            car.getAssemblyDirection(),
                            local,
                            event.getPoseStack(),
                            buffers,
                            eye,
                            partial,
                            light);
            if (i + 1 >= system.getCarriages().size() || i + 1 >= train.carriages.size()) continue;
            var other = train.carriages.get(i + 1).anyAvailableEntity();
            if (other == null
                    || !(other.getContraption() instanceof CarriageContraption peer)
                    || other.level() != mc.level
                    || other.isRemoved()) continue;
            var remote = system.getCarriages().get(i + 1).ports;
            for (var a : local.all()) {
                if (a.leading()
                        || a.port().line().mechanical()
                        || a.port().mate() == null
                        || entity.getContraption().isHiddenInPortal(a.pos())) continue;
                for (var b : remote.all()) {
                    if (!b.leading()
                            || !a.port().coupled(b.port())
                            || other.getContraption().isHiddenInPortal(b.pos())) continue;
                    var start =
                            entity.toGlobalVector(a.outlet(car.getAssemblyDirection()), partial);
                    var end = other.toGlobalVector(b.outlet(peer.getAssemblyDirection()), partial);
                    var flexible = FlexibleLinkRenderer.forLine(a.port().line());
                    if (flexible != null) {
                        double drop =
                                flexible == FlexibleLinkRenderer.AIR
                                        ? HoseGeometry.drop(
                                                a,
                                                local.mechanical(false),
                                                car.getAssemblyDirection(),
                                                b,
                                                remote.mechanical(true),
                                                peer.getAssemblyDirection())
                                        : flexible.cableDrop();
                        flexible.render(
                                event.getPoseStack(),
                                buffers,
                                start.subtract(eye),
                                end.subtract(eye),
                                light,
                                drop,
                                LinkPreview.progress(a.port(), b.port(), partial));
                        drewLinks = true;
                        drewHoses |= flexible == FlexibleLinkRenderer.AIR;
                        continue;
                    }
                }
            }
        }
        if (drewLinks) buffers.endBatch(SPAN);
        if (drewHoses) buffers.endBatch(FlexibleLinkRenderer.METAL);
    }
}
