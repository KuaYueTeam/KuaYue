package cn.kycraft.kuayue.notice;

import cn.kycraft.kuayue.KuaYue;

import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;

/** Tells a joining client whether the server runs a nightly KuaYue build. */
public record NightlyStatusPayload(boolean serverNightly) implements CustomPacketPayload {
    public static final Type<NightlyStatusPayload> TYPE =
            new Type<>(ResourceLocation.fromNamespaceAndPath(KuaYue.MODID, "nightly/status"));
    public static final StreamCodec<FriendlyByteBuf, NightlyStatusPayload> STREAM_CODEC =
            StreamCodec.composite(
                    ByteBufCodecs.BOOL,
                    NightlyStatusPayload::serverNightly,
                    NightlyStatusPayload::new
            );

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
