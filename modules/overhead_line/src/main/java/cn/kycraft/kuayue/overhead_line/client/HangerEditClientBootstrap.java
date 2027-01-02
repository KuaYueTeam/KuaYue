package cn.kycraft.kuayue.overhead_line.client;

import cn.kycraft.kuayue.KuaYue;
import cn.kycraft.kuayue.overhead_line.network.HangerEditNetwork;
import cn.kycraft.kuayue.overhead_line.block.support.OverheadModelBlockEntity;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;

/** Installs callbacks without making the common protocol link any client classes. */
@EventBusSubscriber(modid = KuaYue.MODID, value = Dist.CLIENT)
public final class HangerEditClientBootstrap {
    private HangerEditClientBootstrap() {}

    @SubscribeEvent
    public static void registerClientHandlers(RegisterPayloadHandlersEvent event) {
        cn.kycraft.kuayue.overhead_line.network.OverheadSupportEditNetwork.setClientHandlers(data -> {
            var client = net.minecraft.client.Minecraft.getInstance();
            if (client.level != null && client.player != null && client.level.dimension().location().equals(data.dimension())
                    && cn.kycraft.kuayue.overhead_line.block.support.OverheadSupportType.fromId(data.variant()) != null)
                client.setScreen(new OverheadSupportDemoScreen(data));
        }, data -> {
            if (net.minecraft.client.Minecraft.getInstance().screen instanceof OverheadSupportDemoScreen screen)
                screen.acceptResult(data);
        });
        HangerEditNetwork.setClientHandlers(HangerEditClient::open, HangerEditClient::state);
        OverheadModelBlockEntity.onHangerCommit(OverheadLineRenderEvents::hangerCommitted);
        cn.kycraft.kuayue.overhead_line.wire.OverheadLineSync.onReplaced(OverheadLineRenderEvents::wireReplaced);
    }
}
