package cn.kycraft.kuayue.mixins.client;

import cn.kycraft.lattice.create.content.train.graph.RailwayData;
import cn.kycraft.lattice.create.content.train.graph.RailwayManager;
import net.neoforged.neoforge.server.ServerLifecycleHooks;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Workaround for remote multiplayer clients where KasugaLibNext's server-only {@link RailwayManager}
 * {@code SavedData} is never loaded, preventing {@code IllegalStateException: The level is not loaded yet.}
 * during Create's {@code create:sync_rail_graph} packet handling.
 */
@Mixin(value = RailwayManager.class, remap = false)
public abstract class KasugaRailwayManagerClientMixin {

    @Unique
    private final RailwayData kuayue$clientFallbackData = new RailwayData();

    @Inject(method = "getData", at = @At("HEAD"), cancellable = true)
    private void kuayue$fallbackOnRemoteClient(CallbackInfoReturnable<RailwayData> cir) {
        if (ServerLifecycleHooks.getCurrentServer() == null) {
            cir.setReturnValue(this.kuayue$clientFallbackData);
        }
    }
}
