package cn.kycraft.kuayue.mixins;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.ServerGamePacketListenerImpl;
import net.minecraft.world.phys.Vec3;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/**
 * 把服务端 {@code UseItemOnPacket} 的可达校验改为「直线距离 9 格内」（球面距离，平方阈值 81）。
 *
 * <p>原版有两道门：</p>
 * <ol>
 *   <li>外层 {@code ServerPlayer.canInteractWithBlock(blockPos, 1.0)}：眼位到方块 AABB 距离 &lt; 4.5+1；</li>
 *   <li>内层 {@code vec3.subtract(atCenterOf(blockPos))} 后逐轴 {@code |x/y/z| < 1.0000001}。</li>
 * </ol>
 *
 * <p>这里只替换 {@code handleUseItemOn} 内的这两个调用点，不改 {@code Player.canInteractWithBlock}。
 * 内层 {@code subtract} 的结果（局部变量 vec31）在原方法里只用于那三个逐轴比较，
 * 后面不再使用；因此命中点在 9 格内时返回 {@link Vec3#ZERO} 让它通过原判定，
 * 超过 9 格时返回原差向量使其继续走原有的 else 警告分支。
 * （差向量长度 &gt; 9 时必有某一轴绝对值 &gt; 9/√3 &gt; 1.0000001，不会误过。）</p>
 */
@Mixin(ServerGamePacketListenerImpl.class)
public abstract class ServerUseItemOnReachMixin {

    /** 直线距离上限 9 格。 */
    private static final double KUAYUE_USE_ITEM_ON_REACH = 9.0D;
    private static final double KUAYUE_USE_ITEM_ON_REACH_SQR = KUAYUE_USE_ITEM_ON_REACH * KUAYUE_USE_ITEM_ON_REACH;

    @WrapOperation(
        method = "handleUseItemOn(Lnet/minecraft/network/protocol/game/ServerboundUseItemOnPacket;)V",
        at = @At(
            value = "INVOKE",
            target = "Lnet/minecraft/server/level/ServerPlayer;canInteractWithBlock(Lnet/minecraft/core/BlockPos;D)Z"
        )
    )
    private boolean kuayue$useItemOnReachGate(ServerPlayer player, BlockPos blockPos, double distance, Operation<Boolean> original) {
        return player.getEyePosition().distanceToSqr(Vec3.atCenterOf(blockPos)) <= KUAYUE_USE_ITEM_ON_REACH_SQR;
    }

    @WrapOperation(
        method = "handleUseItemOn(Lnet/minecraft/network/protocol/game/ServerboundUseItemOnPacket;)V",
        at = @At(
            value = "INVOKE",
            target = "Lnet/minecraft/world/phys/Vec3;subtract(Lnet/minecraft/world/phys/Vec3;)Lnet/minecraft/world/phys/Vec3;"
        )
    )
    private Vec3 kuayue$useItemOnHitLocationGate(Vec3 location, Vec3 blockCenter, Operation<Vec3> original) {
        Vec3 offset = original.call(location, blockCenter);
        return offset.lengthSqr() <= KUAYUE_USE_ITEM_ON_REACH_SQR ? Vec3.ZERO : offset;
    }
}
