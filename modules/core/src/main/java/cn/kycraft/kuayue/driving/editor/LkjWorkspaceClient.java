package cn.kycraft.kuayue.driving.editor;

import cn.kycraft.kuayue.driving.card.IckglScreen;
import cn.kycraft.kuayue.driving.data.*;

import net.neoforged.neoforge.network.PacketDistributor;

import java.util.*;

/** Client holds only a display mirror; all mutations go to the bound server workspace. */
public final class LkjWorkspaceClient {
    private LkjWorkspaceClient() {}

    public static LkjWorkspacePackets.Snapshot view;
    public static LkjData.Project project = LkjData.Project.empty("");
    private static long sequence;

    public static void open(boolean card) {
        //@TODO: Replacing with computer block
        PacketDistributor.sendToServer(
                new LkjWorkspacePackets.Request(
                        new UUID(0, 0),
                        0,
                        card
                                ? LkjWorkspacePackets.Operation.OPEN_CARD
                                : LkjWorkspacePackets.Operation.OPEN_EDITOR,
                        null,
                        List.of()));
    }

    public static long action(LkjWorkspacePackets.Operation op, UUID route, String... values) {
        return action(op, route, List.of(values));
    }

    public static long action(LkjWorkspacePackets.Operation op, UUID route, List<String> values) {
        if (view == null) return -1;
        long submitted = ++sequence;
        PacketDistributor.sendToServer(
                new LkjWorkspacePackets.Request(view.session(), submitted, op, route, values));
        return submitted;
    }

    public static void accept(LkjWorkspacePackets.Snapshot snapshot) {
        try {
            var next = LkjDataCodec.decodeProject(snapshot.project());
            if (!snapshot.open() && (view == null || !view.session().equals(snapshot.session())))
                return;
            view = snapshot;
            project = next;
            sequence = Math.max(sequence, snapshot.sequence());
            if (snapshot.open()) {
                sequence = snapshot.sequence();
                if (snapshot.card()) IckglScreen.open();
                else CompilerScreen.open();
            } else {
                if (net.minecraft.client.Minecraft.getInstance().screen instanceof CompilerScreen s)
                    s.refresh();
                if (snapshot.card()) IckglScreen.refresh(snapshot);
            }
        } catch (Exception e) {
            if (net.minecraft.client.Minecraft.getInstance().player != null)
                net.minecraft.client.Minecraft.getInstance()
                        .player
                        .displayClientMessage(
                                net.minecraft.network.chat.Component.literal(
                                        "工作区状态不可读：" + e.getMessage()),
                                false);
        }
    }
}
