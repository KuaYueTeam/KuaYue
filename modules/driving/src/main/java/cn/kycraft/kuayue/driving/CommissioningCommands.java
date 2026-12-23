package cn.kycraft.kuayue.driving;

import com.mojang.brigadier.arguments.IntegerArgumentType;

import net.minecraft.commands.Commands;
import net.minecraft.commands.arguments.coordinates.BlockPosArgument;
import net.neoforged.neoforge.event.RegisterCommandsEvent;

/** Operator shortcuts use installed software on nearby computers. */
public final class CommissioningCommands {
    public static void register(RegisterCommandsEvent e) {
        e.getDispatcher()
                .register(
                        Commands.literal("lkj")
                                .requires(s -> s.hasPermission(2))
                                .then(
                                        Commands.literal("observe")
                                                .then(
                                                        Commands.argument(
                                                                        "position",
                                                                        BlockPosArgument.blockPos())
                                                                .executes(
                                                                        c -> {
                                                                            CabMenu.observe(
                                                                                    c.getSource()
                                                                                            .getPlayerOrException(),
                                                                                    BlockPosArgument
                                                                                            .getLoadedBlockPos(
                                                                                                    c,
                                                                                                    "position"),
                                                                                    -1);
                                                                            return 1;
                                                                        })
                                                                .then(
                                                                        Commands.argument(
                                                                                        "entity",
                                                                                        IntegerArgumentType
                                                                                                .integer(
                                                                                                        0))
                                                                                .executes(
                                                                                        c -> {
                                                                                            CabMenu
                                                                                                    .observe(
                                                                                                            c.getSource()
                                                                                                                    .getPlayerOrException(),
                                                                                                            BlockPosArgument
                                                                                                                    .getBlockPos(
                                                                                                                            c,
                                                                                                                            "position"),
                                                                                                            IntegerArgumentType
                                                                                                                    .getInteger(
                                                                                                                            c,
                                                                                                                            "entity"));
                                                                                            return 1;
                                                                                        }))))
                                .then(
                                        Commands.literal("equipment")
                                                .then(
                                                        Commands.argument(
                                                                        "position",
                                                                        BlockPosArgument.blockPos())
                                                                .executes(
                                                                        c -> {
                                                                            EquipmentMenu.open(
                                                                                    c.getSource()
                                                                                            .getPlayerOrException(),
                                                                                    BlockPosArgument
                                                                                            .getLoadedBlockPos(
                                                                                                    c,
                                                                                                    "position"));
                                                                            return 1;
                                                                        })
                                                                .then(
                                                                        Commands.argument(
                                                                                        "entity",
                                                                                        IntegerArgumentType
                                                                                                .integer(
                                                                                                        0))
                                                                                .executes(
                                                                                        c -> {
                                                                                            EquipmentMenu
                                                                                                    .open(
                                                                                                            c.getSource()
                                                                                                                    .getPlayerOrException(),
                                                                                                            BlockPosArgument
                                                                                                                    .getBlockPos(
                                                                                                                            c,
                                                                                                                            "position"),
                                                                                                            IntegerArgumentType
                                                                                                                    .getInteger(
                                                                                                                            c,
                                                                                                                            "entity"));
                                                                                            return 1;
                                                                                        }))))
                                .then(
                                        Commands.literal("maintenance")
                                                .then(
                                                        Commands.argument(
                                                                        "position",
                                                                        BlockPosArgument.blockPos())
                                                                .then(
                                                                        Commands.argument(
                                                                                        "entity",
                                                                                        IntegerArgumentType
                                                                                                .integer(
                                                                                                        0))
                                                                                .executes(
                                                                                        c -> {
                                                                                            var p =
                                                                                                    c.getSource()
                                                                                                            .getPlayerOrException();
                                                                                            CabMenu
                                                                                                    .openMaintenance(
                                                                                                            p,
                                                                                                            BlockPosArgument
                                                                                                                    .getBlockPos(
                                                                                                                            c,
                                                                                                                            "position"),
                                                                                                            IntegerArgumentType
                                                                                                                    .getInteger(
                                                                                                                            c,
                                                                                                                            "entity"));
                                                                                            if (p.containerMenu
                                                                                                            instanceof
                                                                                                            com
                                                                                                                                    .lowdragmc
                                                                                                                                    .lowdraglib2
                                                                                                                                    .gui
                                                                                                                                    .holder
                                                                                                                                    .ModularUIContainerMenu
                                                                                                                            m
                                                                                                    && m.uiHolder
                                                                                                            instanceof
                                                                                                            CabMenu
                                                                                                                            menu)
                                                                                                menu
                                                                                                        .openMaintenance();
                                                                                            return 1;
                                                                                        })))));
    }
}
