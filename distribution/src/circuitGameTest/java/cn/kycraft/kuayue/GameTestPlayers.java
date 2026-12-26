package cn.kycraft.kuayue;

import com.mojang.authlib.GameProfile;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.network.*;
import net.minecraft.network.protocol.*;
import net.minecraft.server.level.*;
import net.minecraft.server.network.*;

import java.util.UUID;

/** Server players with normal menu and inventory handling and no remote socket. */
public final class GameTestPlayers {
    private GameTestPlayers() {}

    /** Place a test player above the given absolute block. */
    public static ServerPlayer player(GameTestHelper h, String name, BlockPos pos) {
        var l = h.getLevel();
        var p =
                new ServerPlayer(
                        l.getServer(),
                        l,
                        new GameProfile(UUID.randomUUID(), name),
                        ClientInformation.createDefault());
        p.connection =
                new ServerGamePacketListenerImpl(
                        l.getServer(),
                        new Connection(PacketFlow.SERVERBOUND),
                        p,
                        CommonListenerCookie.createInitial(p.getGameProfile(), false)) {
                    @Override
                    public void send(Packet<?> packet) {}

                    @Override
                    public void send(Packet<?> packet, PacketSendListener listener) {}
                };
        p.setPos(pos.getX() + .5, pos.getY() + 1, pos.getZ() + .5);
        return p;
    }
}
