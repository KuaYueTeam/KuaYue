package cn.kycraft.kuayue.overhead_line.pantograph.network;

import cn.kycraft.kuayue.KuaYue;
import cn.kycraft.kuayue.overhead_line.pantograph.entity.PantographIdentity;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;

/** Client animation acknowledgement only. Never grants power or changes geometry. */
public record RaiseFinished(PantographIdentity identity)
        implements CustomPacketPayload {
    public static final Type<RaiseFinished> TYPE = new Type<>(
            ResourceLocation.fromNamespaceAndPath(KuaYue.MODID, "pantograph/raise_finished"));

    public static final StreamCodec<RegistryFriendlyByteBuf, RaiseFinished> CODEC =
            new StreamCodec<>() {
                @Override
                public RaiseFinished decode(RegistryFriendlyByteBuf buf) {
                    return new RaiseFinished(PantographNetCodecs.readIdentity(buf));
                }

                @Override
                public void encode(RegistryFriendlyByteBuf buf, RaiseFinished value) {
                    PantographNetCodecs.writeIdentity(buf, value.identity());
                }
            };

    @Override
    public Type<RaiseFinished> type() {
        return TYPE;
    }
}
