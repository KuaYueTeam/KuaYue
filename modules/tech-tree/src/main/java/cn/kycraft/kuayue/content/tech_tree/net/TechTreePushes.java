package cn.kycraft.kuayue.content.tech_tree.net;

import cn.kycraft.kuayue.content.tech_tree.net.TechTreeRpc;
import net.minecraft.server.level.ServerPlayer;

/** Pushes an unsolicited snapshot refresh (visibility changes that happen outside the board). */
public final class TechTreePushes {

    private TechTreePushes() {
    }

    public static void send(ServerPlayer player) {
        TechTreeRpc.pushSnapshot(player, TreeSnapshot.build(player));
    }
}
