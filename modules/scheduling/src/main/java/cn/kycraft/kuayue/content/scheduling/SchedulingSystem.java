package cn.kycraft.kuayue.content.scheduling;

import cn.kycraft.kuayue.content.scheduling.transportancy.StationDispatcher;
import cn.kycraft.kuayue.interlocking.dispatch.InterlockingDispatch;

import com.mojang.brigadier.arguments.StringArgumentType;

import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.network.chat.Component;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.RegisterCommandsEvent;

import java.util.*;

@EventBusSubscriber(modid = "kuayue")
public final class SchedulingSystem {
    public static final StationDispatcher DISPATCH = InterlockingDispatch::stations;

    @SubscribeEvent
    public static void register(RegisterCommandsEvent event) {
        var target =
                Commands.argument("station", StringArgumentType.greedyString())
                        .suggests(
                                (c, b) -> {
                                    for (var station :
                                            DISPATCH.stations(c.getSource().getLevel())) {
                                        String key = station.name();
                                        if (key.startsWith(b.getRemaining())) b.suggest(key);
                                        if (b.getRemaining().startsWith(key + " "))
                                            for (var signal : station.signals()) {
                                                String choice = key + " " + signal.number();
                                                if (choice.startsWith(b.getRemaining()))
                                                    b.suggest(choice);
                                            }
                                    }
                                    return b.buildFuture();
                                })
                        .executes(
                                c ->
                                        query(
                                                c.getSource(),
                                                StringArgumentType.getString(c, "station").trim()));
        var dispatch =
                Commands.literal("dispatch")
                        .requires(s -> s.hasPermission(2))
                        .executes(c -> query(c.getSource(), ""))
                        .then(target);
        event.getDispatcher().register(Commands.literal("kuayue").then(dispatch));
    }

    private static int query(CommandSourceStack source, String args) {
        var messages = DispatchReadout.describe(DISPATCH.stations(source.getLevel()), args);
        for (var message : messages) source.sendSuccess(() -> Component.literal(message), false);
        return messages.size();
    }
}
