package cn.kycraft.kuayue.storage;

import static org.junit.jupiter.api.Assertions.*;

import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.UUID;
import java.util.function.Supplier;

class UsbDrivesTest {
    @TempDir Path root;

    @Test
    void identityTagPersistsStablyAndShortIdMatchesPrefix() {
        var tag = new CompoundTag();
        assertNull(UsbDrives.readIdentity(tag));
        assertEquals("", UsbDrives.shortId(null));

        UUID first = UsbDrives.ensureIdentity(tag);
        assertNotNull(first);
        assertEquals(first, UsbDrives.readIdentity(tag));
        assertEquals(first, UsbDrives.ensureIdentity(tag));
        assertEquals(first.toString().substring(0, 8), UsbDrives.shortId(first));
    }

    @Test
    void usbVolumeCopiesFilesAndEnforcesPathIsolation() throws IOException {
        Path pcRoot = Files.createDirectory(root.resolve("pc"));
        Path usbRoot = Files.createDirectory(root.resolve("usb"));
        UUID pcId = UUID.randomUUID();
        UUID usbId = UUID.randomUUID();

        try (var pc = new PathWorkVolume(pcId, pcRoot);
                var usb = new PathWorkVolume(usbId, usbRoot)) {
            pc.write("系统/desktop.json", "[]".getBytes(StandardCharsets.UTF_8));
            pc.write("cbi/qinghe.cbi", new byte[] {1, 2, 3, 4});

            try (var pcUser = pc.excludingRoots("系统")) {
                UsbDrives.copyFile(pcUser, usb, "cbi/qinghe.cbi");
                assertArrayEquals(new byte[] {1, 2, 3, 4}, usb.read("cbi/qinghe.cbi"));
                assertThrows(IOException.class, () -> UsbDrives.copyFile(pcUser, usb, "系统/desktop.json"));

                usb.write("survey/line_a.nbt", new byte[] {9, 8, 7});
                UsbDrives.copyFile(usb, pcUser, "survey/line_a.nbt");
                assertArrayEquals(new byte[] {9, 8, 7}, pc.read("survey/line_a.nbt"));

                // Overwriting or deleting on USB must not affect the PC volume.
                usb.write("cbi/qinghe.cbi", new byte[] {42});
                usb.delete("survey/line_a.nbt");
                assertArrayEquals(new byte[] {1, 2, 3, 4}, pc.read("cbi/qinghe.cbi"));
                assertArrayEquals(new byte[] {9, 8, 7}, pc.read("survey/line_a.nbt"));
                assertArrayEquals(new byte[] {42}, usb.read("cbi/qinghe.cbi"));
                assertFalse(usb.paths().contains("survey/line_a.nbt"));

                // Path traversal must be rejected on both sides.
                for (String bad : List.of("../escape", "/abs/path", "a\\b", "")) {
                    assertThrows(IOException.class, () -> UsbDrives.copyFile(usb, pcUser, bad), bad);
                    assertThrows(IOException.class, () -> UsbDrives.copyFile(pcUser, usb, bad), bad);
                }

                // System root stays protected when copying back from USB.
                usb.write("系统/desktop.json", "bad".getBytes(StandardCharsets.UTF_8));
                assertThrows(IOException.class, () -> UsbDrives.copyFile(usb, pcUser, "系统/desktop.json"));
                assertArrayEquals("[]".getBytes(StandardCharsets.UTF_8), pc.read("系统/desktop.json"));
            }
        }
    }

    @Test
    void workstationIncludesCbiSoftwareAndSafeDefaults() {
        assertEquals("cbi", SoftwareReg.key(SoftwareReg.builtin("cbi")));
        assertEquals("other:cbi", SoftwareReg.key(net.minecraft.resources.ResourceLocation.parse("other:cbi")));

        Workstation minimal =
                new Workstation() {
                    @Override public boolean connected() { return true; }
                    @Override public boolean valid(ServerPlayer player) { return true; }
                    @Override public WorkVolume volume() { return null; }
                    @Override public byte[] scan() { return new byte[0]; }
                    @Override public List<String> scans() { return List.of(); }
                    @Override public String selectedScan() { return ""; }
                    @Override public void selectScan(String path) {}
                    @Override public Reader reader() { return null; }
                    @Override public void printSheets(int count, Supplier<List<ItemStack>> job) {}
                };
        assertNull(minimal.usb());
        assertEquals(List.of(), minimal.linkedEndpoints());
    }

    @Test
    void swapAndCopyUseFullIdentityAndExplicitReplacement() throws Exception {
        var id = UUID.randomUUID();
        var samePrefix = new UUID(id.getMostSignificantBits(), id.getLeastSignificantBits() + 1);
        assertEquals(UsbDrives.shortId(id), UsbDrives.shortId(samePrefix));
        assertThrows(IllegalArgumentException.class, () -> UsbDrives.requireCurrent(id, samePrefix));
        assertThrows(IllegalArgumentException.class, () -> UsbDrives.requireCurrent(id, null));
        assertThrows(IllegalArgumentException.class, () -> UsbDrives.requireCurrent(null, null));
        UsbDrives.requireCurrent(id, id);
        try (var disk = new PathWorkVolume(id, root.resolve("local"));
             var usb = new PathWorkVolume(samePrefix, root.resolve("portable"))) {
            var path = "测绘图纸/同名.nbt";
            disk.write(path, new byte[]{1});
            usb.write(path, new byte[]{2});
            assertThrows(IOException.class, () -> UsbDrives.copyFile(usb, disk, path));
            assertArrayEquals(new byte[]{1}, disk.read(path));
            UsbDrives.copyFile(usb, disk, path, true);
            assertArrayEquals(new byte[]{2}, disk.read(path));
        }
    }
}
