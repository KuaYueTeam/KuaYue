package cn.kycraft.kuayue.interlocking.signal;

import static net.minecraft.commands.Commands.*;

import com.mojang.brigadier.arguments.StringArgumentType;
import com.simibubi.create.Create;
import com.simibubi.create.foundation.blockEntity.SmartBlockEntity;

import net.minecraft.commands.arguments.coordinates.BlockPosArgument;
import net.minecraft.network.chat.Component;
import net.neoforged.neoforge.event.RegisterCommandsEvent;

import java.util.Locale;

/** Deterministic lamp test on a physical signal. No spontaneous failures in normal play. */
public final class FilamentCommand {
    private FilamentCommand() {}

    public static void register(RegisterCommandsEvent event) {
        var lamp = argument("lamp", StringArgumentType.string());
        for (var fault : Filaments.Fault.values()) {
            var name = fault.name().toLowerCase(Locale.ROOT);
            lamp.then(
                    literal(name)
                            .executes(
                                    c -> {
                                        var source = c.getSource();
                                        var pos = BlockPosArgument.getLoadedBlockPos(c, "pos");
                                        var id =
                                                StringArgumentType.getString(c, "lamp")
                                                        .toUpperCase(Locale.ROOT);
                                        var be = source.getLevel().getBlockEntity(pos);
                                        var equipment =
                                                be instanceof SmartBlockEntity smart
                                                        ? smart.getBehaviour(
                                                                SignalConfigurationBehaviour.TYPE)
                                                        : null;
                                        var signal = equipment == null ? null : equipment.signal();
                                        if (signal == null) {
                                            source.sendFailure(Component.literal("这里没有已接入轨道的信号机"));
                                            return 0;
                                        }
                                        boolean fitted =
                                                signal.configuration().columns().stream()
                                                        .flatMap(column -> column.lamps().stream())
                                                        .anyMatch(
                                                                l ->
                                                                        l.color()
                                                                                        != SignalConfiguration
                                                                                                .Color
                                                                                                .K
                                                                                && l.id().equals(
                                                                                                id));
                                        if (!fitted
                                                && !(id.startsWith("@I")
                                                        && signal.levels().containsKey(id))) {
                                            source.sendFailure(Component.literal("未安装灯位 " + id));
                                            return 0;
                                        }
                                        signal.filaments.set(id, fault);
                                        Create.RAILWAYS.markTracksDirty();
                                        source.sendSuccess(
                                                () ->
                                                        Component.literal(
                                                                pos.toShortString()
                                                                        + " · "
                                                                        + id
                                                                        + " · "
                                                                        + name),
                                                true);
                                        return 1;
                                    }));
        }
        event.getDispatcher()
                .register(
                        literal("kuayue")
                                .then(
                                        literal("filament")
                                                .requires(s -> s.hasPermission(2))
                                                .then(
                                                        argument("pos", BlockPosArgument.blockPos())
                                                                .then(lamp))));
    }
}
