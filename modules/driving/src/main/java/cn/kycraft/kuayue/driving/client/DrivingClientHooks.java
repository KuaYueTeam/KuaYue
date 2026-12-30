package cn.kycraft.kuayue.driving.client;

import cn.kycraft.kuayue.driving.CabMenu;
import cn.kycraft.kuayue.driving.CabModule;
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
    public static void screens(net.neoforged.neoforge.client.event.RegisterMenuScreensEvent event) {
        event.register(CabModule.EQUIPMENT.get(), EquipmentScreen::new);
    }

    /** Let the handheld scale inspect any Create carriage part before its own use action. */
    @SubscribeEvent(priority = net.neoforged.bus.api.EventPriority.HIGHEST)
    public static void scale(net.neoforged.neoforge.client.event.InputEvent.InteractionKeyMappingTriggered event) {
        if (!event.isUseItem()) return;
        var mc = net.minecraft.client.Minecraft.getInstance();
        if (mc.player == null || mc.gameMode == null || mc.screen != null
                || !(mc.player.getItemInHand(event.getHand()).getItem()
                        instanceof cn.kycraft.kuayue.driving.CarriageScale)
                || cn.kycraft.kuayue.driving.CarriageScale.pick(mc.player) == null) return;
        event.setCanceled(true);
        event.setSwingHand(true);
        mc.gameMode.useItem(mc.player, event.getHand());
    }

    @SubscribeEvent
    public static void onClientSetup(FMLClientSetupEvent event) {
        ClientUiHooks.register(CabMenu.class, CabLayout::build);
        ClientUiHooks.register(EquipmentMenu.class, EquipmentLayout::build);
        LkjWorkspaceMenu.setClientViewFactory(
                (client, card) ->
                        card
                                ? CardWorkspaceView.build(client)
                                : CompilerWorkspaceView.build(client),
                cn.kycraft.kuayue.client.ui.ComputerWorkspace::new);
        EquipmentPackets.setIndicatorHandler(EquipmentRenderer::receive);
        cn.kycraft.kuayue.driving.CabPackets.onScreen(CabRenderer::receive);
    }
}
