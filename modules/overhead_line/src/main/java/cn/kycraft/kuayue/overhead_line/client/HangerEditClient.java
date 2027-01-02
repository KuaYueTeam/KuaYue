package cn.kycraft.kuayue.overhead_line.client;

import cn.kycraft.kuayue.overhead_line.block.support.HangerCatalog;
import cn.kycraft.kuayue.overhead_line.network.HangerEditNetwork;
import net.minecraft.client.Minecraft;
import net.neoforged.neoforge.network.PacketDistributor;

/** S2C endpoints, installed only by the Dist.CLIENT bootstrap. */
public final class HangerEditClient {
    private HangerEditClient() {}

    public static void open(HangerEditNetwork.Open data) {
        Minecraft client = Minecraft.getInstance();
        if (!client.isSameThread()) {
            client.execute(() -> open(data));
            return;
        }
        if (client.player == null || client.level == null || client.getConnection() == null) return;
        if (HangerCatalog.find(data.variant()) == null) {
            PacketDistributor.sendToServer(new HangerEditNetwork.Edit(data.pos(), data.variant(), data.adjustment(),
                    data.token(), 1, true));
            return;
        }
        client.setScreen(new HangerAdjustScreen(data));
    }

    public static void state(HangerEditNetwork.State data) {
        Minecraft client = Minecraft.getInstance();
        if (!client.isSameThread()) {
            client.execute(() -> state(data));
            return;
        }
        if (client.screen instanceof HangerAdjustScreen screen) screen.acceptState(data);
    }
}
