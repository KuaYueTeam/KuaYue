package cn.kycraft.kuayue.driving.workspace;

import cn.kycraft.kuayue.driving.data.*;
import cn.kycraft.kuayue.driving.survey.LkjSurveyImport.ImportOption;
import cn.kycraft.kuayue.driving.survey.LkjJourneyPlan;
import cn.kycraft.kuayue.interlocking.survey.SurveyOverview;
import net.minecraft.world.phys.Vec3;
import cn.kycraft.lattice.core.ui.SharedFrames;

import com.lowdragmc.lowdraglib2.gui.holder.ModularUIContainerMenu;
import com.lowdragmc.lowdraglib2.gui.sync.SyncValue;
import com.lowdragmc.lowdraglib2.gui.ui.*;
import com.mojang.authlib.GameProfile;

import io.netty.buffer.Unpooled;

import net.minecraft.gametest.framework.*;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.*;
import net.minecraft.network.chat.*;
import net.minecraft.network.chat.contents.TranslatableContents;
import net.minecraft.network.protocol.*;
import net.minecraft.network.protocol.common.ClientboundCustomPayloadPacket;
import net.minecraft.server.level.*;
import net.minecraft.server.network.*;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

import java.util.*;

public final class WorkspaceMenuGameTest {
    @PrefixGameTestTemplate(false)
    @GameTest(templateNamespace = "kuayue", template = "circuit_probe", timeoutTicks = 100)
    public static void ldlibSynchronizesWorkspaceAndPreservesLocalizedMessages(
            GameTestHelper helper) {
        var option = UUID.randomUUID();
        var station = UUID.randomUUID();
        var visit = UUID.randomUUID();
        var overview = new SurveyOverview(List.of(new SurveyOverview.Station(station, "甲站", Vec3.ZERO)),
                List.of(new SurveyOverview.Stroke(station, visit, List.of(Vec3.ZERO, new Vec3(40, 2, 7)))));
        var original =
                new LkjWorkspace.Snapshot(
                        7,
                        12,
                        false,
                        LkjWorkspace.Operation.IMPORT_OPTIONS,
                        false,
                        LkjData.Project.empty("Example"),
                        "lkj/example/project.nbt",
                        "lkj/example/output",
                        List.of(new LkjWorkspace.FileInfo("2KDATA.DAT", 12, 100)),
                        List.of(),
                        Component.translatable("workspace.kuayue.progress", "2KDATA.DAT", 1, 3),
                        1,
                        3,
                        "2KDATA.DAT",
                        true,
                        42,
                        List.of(
                                new ImportOption(
                                        option,
                                        UUID.randomUUID(),
                                        "Line",
                                        LkjData.LineDirection.UP,
                                        station,
                                        "Origin",
                                        UUID.randomUUID(),
                                        "Destination",
                                        "Route",
                                        1234)),
                        List.of(new LkjSurveyUpdate.Row(UUID.randomUUID(), "甲站", true, LkjSurveyUpdate.Change.UPDATED),
                                new LkjSurveyUpdate.Row(UUID.randomUUID(), "甲乙区间", false, LkjSurveyUpdate.Change.ADDED)),
                        new LkjJourneyPlan(overview, Map.of(option, List.of(visit)), Map.of(), List.of(), List.of(), null),
                        List.of(),
                        null);
        var decoded = LkjWorkspaceCodec.readSnapshot(LkjWorkspaceCodec.writeSnapshot(original));
        helper.assertTrue(original.equals(decoded), "Workspace snapshot survives NBT encoding");
        var text = (TranslatableContents) decoded.status().getContents();
        helper.assertTrue(
                text.getKey().equals("workspace.kuayue.progress"),
                "Translation key reaches the client unchanged");
        helper.assertTrue(
                Arrays.equals(text.getArgs(), new Object[] {"2KDATA.DAT", 1, 3}),
                "Translation arguments survive encoding");

        var level = helper.getLevel();
        var player =
                new ServerPlayer(
                        level.getServer(),
                        level,
                        new GameProfile(UUID.randomUUID(), "WorkspaceTest"),
                        ClientInformation.createDefault());
        var replies = new ArrayList<WorkspaceFrame>();
        player.connection =
                new ServerGamePacketListenerImpl(
                        level.getServer(),
                        new Connection(PacketFlow.SERVERBOUND),
                        player,
                        CommonListenerCookie.createInitial(player.getGameProfile(), false)) {
                    @Override
                    public void send(Packet<?> packet) {
                        if (packet instanceof ClientboundCustomPayloadPacket custom
                                && custom.payload() instanceof WorkspaceFrame frame) replies.add(frame);
                    }

                    @Override
                    public void send(Packet<?> packet, PacketSendListener listener) { send(packet); }
                };
        var pos = helper.absolutePos(new net.minecraft.core.BlockPos(1, 2, 1));
        player.setPos(net.minecraft.world.phys.Vec3.atCenterOf(pos.above()));
        level.setBlockAndUpdate(pos,
                cn.kycraft.kuayue.content.booking.TicketOfficeComputer.BLOCK.get().defaultBlockState());
        var computer = Objects.requireNonNull(level.getBlockEntity(pos));
        cn.kycraft.kuayue.content.booking.SoftwareInstallation.installEditor(helper, player, computer);
        LkjWorkspaceMenu.open(player, false);
        helper.assertTrue(
                player.containerMenu instanceof ModularUIContainerMenu,
                "Editor opens through LDLib's existing container menu");
        var menu = (ModularUIContainerMenu) player.containerMenu;
        helper.assertTrue(
                menu.uiHolder instanceof LkjWorkspaceMenu, "Menu owns its workspace holder");
        var mirror = ModularUI.of(UI.empty(), player);
        var value = new SyncValue<>("workspace", CompoundTag.class, new CompoundTag());
        value.setToSync(false);
        mirror.syncManager.registerSyncValue(value);
        var buffer = new RegistryFriendlyByteBuf(Unpooled.buffer(), level.registryAccess());
        try {
            menu.modularUI.syncManager.writeInitialData(buffer);
            mirror.syncManager.readInitialData(buffer);
            var identity = value.getValue();
            helper.assertTrue(identity.hasUUID("View"), "LDLib supplies the workspace attachment");
            var holder = (LkjWorkspaceMenu) menu.uiHolder;
            var request = new CompoundTag();
            request.putBoolean("Sync", true);
            request.putUUID("View", UUID.randomUUID());
            holder.handleRequest(request);
            helper.assertTrue(replies.isEmpty(), "Another attachment cannot request this workspace");
            request.putUUID("View", identity.getUUID("View"));
            holder.handleRequest(request);
            var receiver = new SharedFrames.Receiver();
            CompoundTag data = null;
            for (var frame : replies) {
                helper.assertTrue(frame.menu() == menu.containerId && frame.view().equals(identity.getUUID("View")),
                        "Every part belongs to this workspace attachment");
                try {
                    data = receiver.accept(frame.part());
                } catch (java.io.IOException invalid) {
                    throw new AssertionError(invalid);
                }
            }
            helper.assertTrue(data != null, "A complete workspace snapshot follows the handshake");
            var initial = LkjWorkspaceCodec.readSnapshot(data);
            helper.assertTrue(
                    initial.sequence() == 0,
                    "LDLib initial synchronization supplies the editor state");
            helper.assertTrue(
                    initial.project().name().isEmpty(),
                    "The first view of a new workstation starts with an empty project");
        } finally {
            buffer.release();
            player.closeContainer();
        }
        helper.succeed();
    }
}
