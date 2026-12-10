package cn.kycraft.kuayue.content.booking.mixin;

import cn.kycraft.kuayue.content.booking.KynServer;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Local;
import com.mojang.authlib.GameProfile;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.server.commands.BanPlayerCommands;
import net.minecraft.server.players.StoredUserEntry;
import net.minecraft.server.players.UserBanList;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

@Mixin(BanPlayerCommands.class)
abstract class KynBanCommandMixin {
    @WrapOperation(method = "banPlayers", at = @At(value = "INVOKE", target =
            "Lnet/minecraft/server/players/UserBanList;add(Lnet/minecraft/server/players/StoredUserEntry;)V"))
    private static void kynReportBan(UserBanList list, StoredUserEntry<GameProfile> entry,
                                     Operation<Void> original, @Local GameProfile profile,
                                     @Local(argsOnly = true) CommandSourceStack source) {
        boolean admin = source.getServer().getPlayerList().isOp(profile);
        original.call(list, entry);
        var record = list.get(profile);
        if (record == entry) KynServer.playerBanned(source.getServer(), profile, admin, record);
    }
}
