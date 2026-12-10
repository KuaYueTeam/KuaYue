package cn.kycraft.kuayue.content.booking.mixin;

import cn.kycraft.kuayue.content.booking.KynServer;
import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.mojang.authlib.GameProfile;
import net.minecraft.server.players.PlayerList;
import org.spongepowered.asm.mixin.Mixin;

@Mixin(PlayerList.class)
abstract class KynOperatorMixin {
    @WrapMethod(method = {"op", "deop"})
    private void kynReportOperatorChange(GameProfile profile, Operation<Void> original) {
        var players = (PlayerList) (Object) this;
        boolean wasListed = players.getOps().get(profile) != null;
        original.call(profile);
        boolean listed = players.getOps().get(profile) != null;
        if (wasListed != listed) KynServer.operatorChange(players.getServer(), profile, listed);
    }
}
