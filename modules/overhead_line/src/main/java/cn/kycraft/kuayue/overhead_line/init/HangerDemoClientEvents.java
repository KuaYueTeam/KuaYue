package cn.kycraft.kuayue.overhead_line.init;

import cn.kycraft.kuayue.KuaYue;
import cn.kycraft.kuayue.overhead_line.client.HangerDemoScreen;
import cn.kycraft.kuayue.overhead_line.client.OverheadSupportDemoScreen;
import net.minecraft.client.Minecraft;
import net.minecraft.commands.Commands;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.ModList;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.fml.loading.FMLLoader;
import net.neoforged.neoforge.client.event.RegisterClientCommandsEvent;

@EventBusSubscriber(modid = KuaYue.MODID, value = Dist.CLIENT)
public final class HangerDemoClientEvents {
    private HangerDemoClientEvents() {}

    @SubscribeEvent
    public static void registerClientCommands(RegisterClientCommandsEvent event) {
        if (FMLLoader.isProduction() || !ModList.get().isLoaded("ldlib2")) return;

        event.getDispatcher().register(Commands.literal("kuayue_hanger_demo").executes(context -> {
            // Open after ChatScreen has finished closing.
            Minecraft.getInstance().tell(HangerDemoScreen::open);
            return 1;
        }));
        event.getDispatcher().register(Commands.literal("kuayue_overhead_support_demo").executes(context -> {
            Minecraft.getInstance().tell(OverheadSupportDemoScreen::open);
            return 1;
        }));
    }
}
