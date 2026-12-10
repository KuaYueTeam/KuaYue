package cn.kycraft.kuayue.content.booking.mixin;

import cn.kycraft.kuayue.content.booking.KynServer;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Local;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.network.chat.Component;
import net.minecraft.server.commands.KickCommand;
import net.minecraft.server.network.ServerGamePacketListenerImpl;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

@Mixin(KickCommand.class)
abstract class KynKickCommandMixin {
    @WrapOperation(method = "kickPlayers", at = @At(value = "INVOKE", target =
            "Lnet/minecraft/server/network/ServerGamePacketListenerImpl;disconnect(Lnet/minecraft/network/chat/Component;)V"))
    private static void kynReportKick(ServerGamePacketListenerImpl connection, Component reason,
                                      Operation<Void> original, @Local(argsOnly = true) CommandSourceStack source) {
        var profile = connection.player.getGameProfile();
        boolean admin = source.getServer().getPlayerList().isOp(profile);
        original.call(connection, reason);
        KynServer.playerKicked(source, profile, admin, reason);
    }
}
