package cn.kycraft.kuayue.driving.card;

import com.mojang.brigadier.builder.LiteralArgumentBuilder;

import net.minecraft.commands.CommandSourceStack;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.RegisterClientCommandsEvent;

@EventBusSubscriber(modid = "kuayue", value = Dist.CLIENT)
public final class IckglCommands {
    @SubscribeEvent
    public static void register(RegisterClientCommandsEvent event) {
        event.getDispatcher()
                .register(
                        LiteralArgumentBuilder.<CommandSourceStack>literal("kuayue")
                                .then(
                                        LiteralArgumentBuilder.<CommandSourceStack>literal(
                                                        "lkj_card")
                                                .executes(
                                                        context -> {
                                                            cn.kycraft.kuayue.driving.editor
                                                                    .LkjWorkspaceClient.open(true);
                                                            return 1;
                                                        })));
    }

    private IckglCommands() {}
}
