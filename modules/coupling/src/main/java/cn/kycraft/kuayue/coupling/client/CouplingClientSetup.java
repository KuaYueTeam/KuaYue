package cn.kycraft.kuayue.coupling.client;

import cn.kycraft.kuayue.coupling.device.CouplingDeviceSystem;
import cn.kycraft.kuayue.coupling.network.TrainCouplingPayloads;
import net.minecraft.client.Minecraft;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.client.event.InputEvent;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.network.PacketDistributor;

public final class CouplingClientSetup {

    private CouplingClientSetup() {}

    public static void register(IEventBus modEventBus) {
        modEventBus.addListener(CouplerOverlayHandler::registerGuiLayers);
        NeoForge.EVENT_BUS.addListener(EventPriority.HIGH, CouplingClientSetup::onInteractionKey);
    }

    private static void onInteractionKey(InputEvent.InteractionKeyMappingTriggered event) {
        if (!event.isUseItem()) {
            return;
        }
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null || mc.screen != null) {
            return;
        }
        CouplerOverlayHandler.AimedCouplerTarget aimed = CouplerOverlayHandler.findAimedTarget(mc, 1.0f);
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
                new TrainCouplingPayloads.TrainDivideRequestPayload(aimed.train().id, aimed.splitIndex())
        );
    }
}
