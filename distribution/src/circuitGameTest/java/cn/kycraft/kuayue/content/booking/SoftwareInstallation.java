package cn.kycraft.kuayue.content.booking;

import cn.kycraft.kuayue.storage.SoftwareReg;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.level.block.entity.BlockEntity;

import java.util.List;

/** Exercise actual registered items and the install action on a physical test computer. */
public final class SoftwareInstallation {
    private SoftwareInstallation() {}

    /** Verify disk identity, denial of an unrelated program and persistence before launch. */
    public static void installEditor(GameTestHelper helper, ServerPlayer player, BlockEntity computer) {
        var pc = (OfficeDevice) computer;
        for (var path : List.of("gsmr_switch", "gsmr_terminal")) {
            var id = SoftwareReg.builtin(path);
            helper.assertTrue(BuiltInRegistries.ITEM.containsKey(id) && BuiltInRegistries.BLOCK.containsKey(id),
                    "Missing radio module equipment " + id);
        }
        for (var path : List.of("trs", "dmkf", "thinker", "design", "cbi", "timetable", "dmis", "stpc", "dmis_maint")) {
            var entry = SoftwareReg.require(SoftwareReg.builtin(path));
            var disk = entry.floppy().getEntry();
            helper.assertTrue(SoftwareReg.isFloppy(disk) && disk.getDefaultInstance().getMaxStackSize() == 1
                    && BuiltInRegistries.ITEM.getKey(disk).equals(SoftwareReg.builtin(path + "_floppy")),
                    "Registered installation disk for " + path);
            helper.assertTrue(entry.standalone() != path.equals("trs"), "Only TRS unlocks a suite");
        }
        var app = SoftwareReg.parse("kuayue:dmkf");
        player.setItemInHand(InteractionHand.MAIN_HAND, app.floppy().getEntry().getDefaultInstance());
        for (var wrong : List.of("kuayue:cbi", "other:dmkf", "dmkf")) {
            ComputerNetwork.handle(player, ComputerNetwork.header(pc.getBlockPos(), pc.disk, "install", wrong));
            helper.assertTrue(pc.installed.isEmpty(), "Wrong disk or unknown software was accepted");
        }
        pc.desk.enter(player.getUUID());
        ComputerNetwork.handle(player, ComputerNetwork.header(pc.getBlockPos(), pc.disk, "launch", app.id().toString()));
        helper.assertTrue(pc.desk.foreground().isEmpty() && player.containerMenu == player.inventoryMenu,
                "An uninstalled application must not take over the desktop");
        pc.desk.leave(player.getUUID());
        ComputerNetwork.handle(player, ComputerNetwork.header(pc.getBlockPos(), pc.disk, "install", app.id().toString()));
        helper.assertTrue(pc.connect(app.id()) != null, "Installation must enable the editor");
        var access = player.level().registryAccess();
        var saved = pc.saveWithoutMetadata(access);
        pc.installed.clear();
        pc.loadWithComponents(saved, access);
        helper.assertTrue(pc.connect(app.id()) != null, "Installed application survives reload");
    }
}
