package cn.kycraft.kuayue.driving.editor;

import cn.kycraft.kuayue.driving.workspace.LkjWorkspaceMenu;

import net.minecraft.commands.Commands;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.RegisterCommandsEvent;

@EventBusSubscriber(modid = "kuayue")
public final class CompilerCommands {
    @SubscribeEvent
    public static void register(RegisterCommandsEvent event) {
        event.getDispatcher()
                .register(
                        Commands.literal("kuayue")
                                .then(
                                        Commands.literal(
                                                        "lkj_editor")
                                                .requires(s -> s.hasPermission(2))
                                                .executes(
                                                        context -> {
                                                            LkjWorkspaceMenu.open(
                                                                    context.getSource()
                                                                            .getPlayerOrException(),
                                                                    false);
                                                            return 1;
                                                        })));
    }

    private CompilerCommands() {}
}
