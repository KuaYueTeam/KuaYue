package cn.kycraft.kuayue.overhead_line.pantograph.network;

import cn.kycraft.kuayue.KuaYue;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;

/**
 * Registers pantograph sync messages. Client handlers are installed by
 * the client bootstrap through each payload's {@code setClientHandler}; this common class never
 * mentions a client-only type, so a dedicated server can load it safely.
 */
@EventBusSubscriber(modid = KuaYue.MODID)
public final class PantographSyncNetwork {
    /** Includes one-shot contact arc events alongside incremental state. */
    public static final String PROTOCOL_VERSION = "10";

    private PantographSyncNetwork() {
    }

    @SubscribeEvent
    public static void register(RegisterPayloadHandlersEvent event) {
        event.registrar(PROTOCOL_VERSION)
                .playToClient(PantographArcPayload.TYPE, PantographArcPayload.CODEC,
                        (data, context) -> context.enqueueWork(data::dispatch))
                .playToServer(RaiseFinished.TYPE, RaiseFinished.CODEC, (message, context) ->
                        context.enqueueWork(() -> cn.kycraft.kuayue.overhead_line.pantograph.power.PantographConnection
                                .onRaiseFinished(context.player(), message.identity())))
                .playToClient(PantographRaiseCommandPayload.TYPE, PantographRaiseCommandPayload.CODEC,
                        (data, context) -> context.enqueueWork(() -> PantographRaiseCommandPayload.dispatch(data)))
                .playToClient(PantographContactStatePayload.TYPE, PantographContactStatePayload.CODEC,
                        (data, context) -> context.enqueueWork(() -> PantographContactStatePayload.dispatch(data)))
                .playToClient(PantographHeightPayload.TYPE, PantographHeightPayload.CODEC,
                        (data, context) -> context.enqueueWork(() -> PantographHeightPayload.dispatch(data)))
                .playToClient(PantographFirstTrackingPayload.TYPE, PantographFirstTrackingPayload.CODEC,
                        (data, context) -> context.enqueueWork(() -> PantographFirstTrackingPayload.dispatch(data)))
                .playToClient(PantographPeriodicCorrectionPayload.TYPE, PantographPeriodicCorrectionPayload.CODEC,
                        (data, context) -> context.enqueueWork(() -> PantographPeriodicCorrectionPayload.dispatch(data)));
    }
}
