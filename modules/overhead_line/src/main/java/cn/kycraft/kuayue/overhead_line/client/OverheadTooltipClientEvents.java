package cn.kycraft.kuayue.overhead_line.client;

import cn.kycraft.kuayue.KuaYue;
import com.simibubi.create.foundation.item.TooltipModifier;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.fml.event.lifecycle.FMLClientSetupEvent;

@EventBusSubscriber(modid = KuaYue.MODID, value = Dist.CLIENT)
public final class OverheadTooltipClientEvents {
    private OverheadTooltipClientEvents() {}

    @SubscribeEvent
    public static void onClientSetup(FMLClientSetupEvent event) {
        event.enqueueWork(() -> TooltipModifier.REGISTRY.registerProvider(OverheadTooltipModifier::forItem));
    }
}
