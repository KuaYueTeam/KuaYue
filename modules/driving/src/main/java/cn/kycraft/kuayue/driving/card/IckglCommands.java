package cn.kycraft.kuayue.driving.card;

import cn.kycraft.kuayue.driving.workspace.LkjWorkspaceMenu;

import net.minecraft.commands.Commands;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.RegisterCommandsEvent;

@EventBusSubscriber(modid = "kuayue")
public final class IckglCommands {
    @SubscribeEvent
    public static void register(RegisterCommandsEvent event) {
        event.getDispatcher()
                .register(
                        Commands.literal("kuayue")
                                .then(
                                        Commands.literal(
                                                        "lkj_card")
                                                .requires(s -> s.hasPermission(2))
                                                .executes(
                                                        context -> {
                                                            LkjWorkspaceMenu.open(
                                                                    context.getSource()
                                                                            .getPlayerOrException(),
                                                                    true);
                                                            return 1;
                                                        })));
    }

    private IckglCommands() {}
}
