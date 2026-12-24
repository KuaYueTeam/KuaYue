package cn.kycraft.kuayue.content.booking;

import static cn.kycraft.kuayue.content.booking.KuaYueFiles.*;
import static org.junit.jupiter.api.Assertions.*;

import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.List;

class KuaYueFilesTest {
    private static final class TestDisk implements Disk {
        byte[] data = new byte[0];
        boolean usb;
        String usbId = "";
        List<String> usbFiles = List.of();
        public byte[] desktop() { return data; }
        public List<String> paths() { return List.of("测绘图纸/清河.nbt", "lkj/default/output/2KDATA.ZMB"); }
        public void write(byte[] bytes) { data = bytes; }
        @Override public boolean usbPresent() { return usb; }
        @Override public String usbId() { return usbId; }
        @Override public List<String> usbPaths() { return usbFiles; }
    }

    @Test void desktopFollowsHardwareAndCannotOverwriteMountedData() throws IOException {
        var disk = new TestDisk();
        var desktop = new KuaYueFiles(disk);
        var file = desktop.create(DOCUMENTS, Kind.TEXT, "备注", "清河");
        var another = new KuaYueFiles(disk);
        assertEquals(file, another.entry(file.id()));
        assertNull(new KuaYueFiles(new TestDisk()).entry(file.id()));
        var folder = another.children(SYSTEM_DISK).stream().filter(e -> e.name().equals("测绘图纸"))
                .findFirst().orElseThrow();
        var scan = another.children(folder.id()).getFirst();
        assertEquals(Kind.RAIL, scan.kind());
        assertEquals("测绘图纸/清河.nbt", scan.content());
        assertFalse(another.writableFolder(folder.id()));
        assertThrows(IllegalArgumentException.class, () -> another.save(scan.id(), "test"));
        assertFalse(new String(disk.data, StandardCharsets.UTF_8).contains("2KDATA"));
    }

    @Test void usbDriveMountsSeparatelyAndUnmountsCleanly() throws IOException {
        var disk = new TestDisk();
        var files = new KuaYueFiles(disk);
        assertFalse(files.usbPresent());
        assertNotNull(files.entry(USB_DRIVE));
        assertFalse(files.writableFolder(USB_DRIVE));
        assertTrue(files.children(USB_DRIVE).isEmpty());

        disk.usb = true;
        disk.usbId = "1234abcd";
        disk.usbFiles = List.of("cbi/qinghe.cbi");
        files.reload();
        assertTrue(files.usbPresent());
        assertEquals("1234abcd", files.usbId());
        var folder = files.children(USB_DRIVE).getFirst();
        assertEquals("cbi", folder.name());
        assertTrue(isUsbEntry(folder.id()));
        assertFalse(files.writableFolder(folder.id()));
        var plan = files.children(folder.id()).getFirst();
        assertEquals(Kind.RAIL, plan.kind());
        assertEquals("cbi/qinghe.cbi", plan.content());
        assertThrows(IllegalArgumentException.class, () -> files.save(plan.id(), "tamper"));

        disk.usb = false;
        disk.usbId = "";
        disk.usbFiles = List.of();
        files.reload();
        assertFalse(files.usbPresent());
        assertTrue(files.children(USB_DRIVE).isEmpty());
    }

    @Test void malformedDesktopCannotCreateLoopsOrImpersonateMountedFiles() {
        for (var id : List.of("a", "vfs:scan", "usb:plan")) {
            String json = """
                    [{"id":"%s","parent":"a","kind":"DIRECTORY","name":"a","content":"","originalParent":""}]
                    """.formatted(id);
            assertThrows(IOException.class, () -> validateDesktop(json.getBytes(StandardCharsets.UTF_8)));
        }
    }
}
