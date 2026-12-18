package cn.kycraft.kuayue.driving.editor;

import com.mojang.brigadier.builder.LiteralArgumentBuilder;

import net.minecraft.commands.CommandSourceStack;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.RegisterClientCommandsEvent;

@EventBusSubscriber(modid = "kuayue", value = Dist.CLIENT)
public final class CompilerCommands {
    @SubscribeEvent
    public static void register(RegisterClientCommandsEvent event) {
        event.getDispatcher()
                .register(
                        LiteralArgumentBuilder.<CommandSourceStack>literal("kuayue")
                                .then(
                                        LiteralArgumentBuilder.<CommandSourceStack>literal(
                                                        "lkj_editor")
                                                .executes(
                                                        context -> {
                                                            // Chat closes after command execution;
                                                            // open on the following client task.
                                                            cn.kycraft.kuayue.driving.editor
                                                                    .LkjWorkspaceClient.open(false);
                                                            return 1;
                                                        })));
    }

    private CompilerCommands() {}
}
