package cn.kycraft.kuayue.coupling.client;

import cn.kycraft.kuayue.coupling.attachment.PortInteraction;
import cn.kycraft.kuayue.coupling.device.CouplingDeviceSystem;
import cn.kycraft.kuayue.coupling.network.TrainCouplingPayloads;

import dev.engine_room.flywheel.lib.model.baked.PartialModel;

import net.minecraft.client.Minecraft;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.InteractionHand;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.client.event.InputEvent;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.network.PacketDistributor;

public final class CouplingClientSetup {

    static final PartialModel HOSE_JOINT =
            PartialModel.of(
                    ResourceLocation.fromNamespaceAndPath("kuayue", "block/fittings/knuckle"));

    private CouplingClientSetup() {}

    public static void register(IEventBus modEventBus) {
        modEventBus.addListener(CouplerOverlayHandler::registerGuiLayers);
        LinkPreview.register();
        cn.kycraft.kuayue.coupling.client.diagnostics.TesterLayout.register();
        modEventBus.addListener(FittingRenderer::register);
        NeoForge.EVENT_BUS.addListener(VehicleEndRenderer::addStaticParts);
        NeoForge.EVENT_BUS.addListener(
                EventPriority.HIGHEST, CouplingClientSetup::onInteractionKey);
    }

    private static void onInteractionKey(InputEvent.InteractionKeyMappingTriggered event) {
        if (!event.isUseItem()) {
            return;
        }
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null || mc.screen != null) {
            return;
        }
        if (mc.player
                .getMainHandItem()
                .is(cn.kycraft.kuayue.coupling.attachment.EndFittings.TESTER.get())) {
            if (mc.hitResult instanceof net.minecraft.world.phys.BlockHitResult hit
                    && hit.getType() == net.minecraft.world.phys.HitResult.Type.BLOCK
                    && mc.player.level().getBlockState(hit.getBlockPos()).is(
                            cn.kycraft.kuayue.coupling.diagnostics.VehicleMonitor.TESTER_TARGETS)) return;
            if (event.getHand() == InteractionHand.MAIN_HAND
                    && cn.kycraft.kuayue.coupling.diagnostics.VehicleMonitor.pick(mc.player)
                            != null) {
                event.setCanceled(true);
                event.setSwingHand(true);
                PacketDistributor.sendToServer(
                        new cn.kycraft.kuayue.coupling.diagnostics.VehiclePackets.Inspect());
            }
            return;
        }
        if (PortInteraction.accepts(mc.player.getMainHandItem())
                && event.getHand() == InteractionHand.MAIN_HAND) {
            var target = LinkPreview.aim(mc, 1);
            if (target != null) {
                if (LinkPreview.pressed) {
                    event.setCanceled(true);
                    event.setSwingHand(false);
                    return;
                }
                LinkPreview.pressed = true;
                if (target.entity() == null) return; // stationary block uses vanilla interaction
                event.setCanceled(true);
                event.setSwingHand(true);
                PacketDistributor.sendToServer(
                        new TrainCouplingPayloads.SocketRequest(target.fitting().port().id()));
            }
            return;
        }
        CouplerOverlayHandler.AimedCouplerTarget aimed =
                CouplerOverlayHandler.findAimedTarget(mc, 1.0f);
        if (aimed == null) {
            return;
        }
        if (mc.player.isShiftKeyDown()) {
            event.setCanceled(true);
            event.setSwingHand(true);
            float initialOffset = 0.0f;
            CouplingDeviceSystem device = CouplingDeviceSystem.get(aimed.train());
            int idx = aimed.entity().carriageIndex;
            if (device != null && idx >= 0 && idx < device.getCarriages().size()) {
                initialOffset = device.getCarriages().get(idx).heightOffset;
            }
            mc.setScreen(new CarriageHeightScreen(aimed.train().id, idx, initialOffset));
            return;
        }
        if (!aimed.canDivide()) {
            return;
        }
        event.setCanceled(true);
        event.setSwingHand(true);
        PacketDistributor.sendToServer(
                new TrainCouplingPayloads.TrainDivideRequestPayload(
                        aimed.train().id, aimed.splitIndex()));
    }
}
