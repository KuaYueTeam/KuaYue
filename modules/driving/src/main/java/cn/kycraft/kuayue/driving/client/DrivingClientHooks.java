package cn.kycraft.kuayue.driving.client;

import cn.kycraft.kuayue.driving.CabMenu;
import cn.kycraft.kuayue.driving.EquipmentMenu;
import cn.kycraft.kuayue.driving.EquipmentPackets;
import cn.kycraft.kuayue.driving.card.CardWorkspaceView;
import cn.kycraft.kuayue.driving.editor.CompilerWorkspaceView;
import cn.kycraft.kuayue.driving.workspace.LkjWorkspaceMenu;
import cn.kycraft.kuayue.spi.ui.ClientUiHooks;

import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.fml.event.lifecycle.FMLClientSetupEvent;

@EventBusSubscriber(modid = "kuayue", value = Dist.CLIENT)
public final class DrivingClientHooks {
    private DrivingClientHooks() {}

    @SubscribeEvent
    public static void onClientSetup(FMLClientSetupEvent event) {
        ClientUiHooks.register(CabMenu.class, CabLayout::build);
        ClientUiHooks.register(EquipmentMenu.class, EquipmentLayout::build);
        LkjWorkspaceMenu.setClientViewFactory(
                (client, card) ->
                        card
                                ? CardWorkspaceView.build(client)
                                : CompilerWorkspaceView.build(client));
        EquipmentPackets.setIndicatorHandler(EquipmentRenderer::receive);
    }
}
