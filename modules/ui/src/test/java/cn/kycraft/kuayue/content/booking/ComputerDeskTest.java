package cn.kycraft.kuayue.content.booking;

import static org.junit.jupiter.api.Assertions.*;

import cn.kycraft.lattice.core.ui.SharedFrames;
import java.util.*;
import net.minecraft.nbt.*;
import org.junit.jupiter.api.Test;

class ComputerDeskTest {
    @Test
    void pictureBelongsToOneOpeningAndStaysOffTheDiskAndDesktopChannel() {
        var desk = new ComputerDesk();
        var player = UUID.randomUUID();
        desk.enter(player);
        desk.foreground("kuayue:design");
        UUID screen = desk.display().getUUID("Screen");
        var image = new byte[ComputerPreview.BYTES];
        assertTrue(desk.preview.publish(player, 10, image));
        var tag = new CompoundTag();
        desk.write(player, tag);
        assertEquals(screen, tag.getUUID("Screen"));
        assertFalse(desk.display().contains("Pixels"));
        assertFalse(tag.contains("Pixels"));
        desk.leave(player);
        assertArrayEquals(image, desk.preview.pixels());
        desk.foreground("");
        assertNull(desk.preview);
        assertFalse(desk.display().hasUUID("Screen"));
        desk.foreground("kuayue:design");
        assertNotEquals(screen, desk.display().getUUID("Screen"));
        assertNull(desk.preview.pixels());
        desk.powerOff();
        assertNull(desk.preview);
    }

    @Test
    void oneWriterAtATimeAndNoBroadcastForRepeatedFrames() {
        var preview = new ComputerPreview();
        var first = UUID.randomUUID();
        var second = UUID.randomUUID();
        var image = new byte[ComputerPreview.BYTES];
        var changed = image.clone();
        changed[0] = 67;
        assertFalse(preview.publish(first, 1, new byte[image.length - 1]));
        assertFalse(preview.publish(first, 1, new byte[image.length + 1]));
        assertTrue(preview.publish(first, 1, image));
        assertFalse(preview.publish(first, 3, changed));
        assertFalse(preview.publish(second, 12, changed));
        assertFalse(preview.publish(first, 41, image.clone()));
        assertFalse(preview.publish(second, 65, changed));
        assertTrue(preview.publish(second, 102, changed));
        preview.leave(second);
        assertTrue(preview.publish(first, 108, image));
    }

    @Test
    void monitorStaysOnWhenTheOperatorLeavesAndOnlyExplicitShutdownPowersItOff() {
        var desk = new ComputerDesk();
        var operator = UUID.randomUUID();
        desk.enter(operator);
        var state = new CompoundTag();
        state.putBoolean("Booted", true);
        state.putString("User", "操作员");
        state.putBoolean("Start", true);
        var windows = new ListTag();
        var editor = window("notepad");
        editor.putString("Text", "未保存文档");
        windows.add(editor);
        state.put("Windows", windows);
        desk.apply(DesktopCommands.between(new CompoundTag(), state));
        desk.leave(operator);

        var display = desk.display();
        assertTrue(desk.viewers().isEmpty());
        assertTrue(display.getBoolean("Desktop"));
        assertTrue(display.getBoolean("Start"));
        assertFalse(display.contains("User"));
        assertFalse(display.contains("Windows"));
        assertFalse(display.contains("View"));
        assertFalse(display.toString().contains("未保存文档"));

        var reloaded = new ComputerDesk();
        reloaded.restorePower(display);
        assertTrue(reloaded.display().getBoolean("Booted"));
        assertFalse(reloaded.display().getBoolean("Desktop"));
        desk.enter(operator);
        desk.powerOff();
        assertTrue(desk.viewers().isEmpty());
        assertTrue(desk.display().getBoolean("Off"));
        desk.enter(operator);
        assertFalse(desk.display().getBoolean("Off"));
        assertFalse(desk.display().getBoolean("Booted"));
        assertTrue(snapshot(desk, operator).isEmpty());
    }

    @Test
    void scannerEditsComposeForLateViewersAndEndWithTheApplication() {
        var a = new ComputerDesk();
        var b = new ComputerDesk();
        UUID player = UUID.randomUUID();
        for (var desk : List.of(a, b)) desk.foreground("SCANNER");
        a.scanner("南站", null);
        a.scanner(null, 2);
        var state = new CompoundTag();
        a.enter(player);
        a.header(player, state);
        assertEquals(2, state.getInt("ScanPage"));
        assertEquals("南站", state.getString("ScanName"));
        b.enter(player);
        b.header(player, state);
        assertEquals("", state.getString("ScanName"));
        assertThrows(IllegalArgumentException.class, () -> a.scanner("x".repeat(65), null));
        a.foreground("");
        assertThrows(IllegalArgumentException.class, () -> a.scanner("旧窗口", null));
        a.foreground("SCANNER");
        a.header(player, state);
        assertEquals(-1, state.getInt("ScanPage"));
        assertEquals("", state.getString("ScanName"));
    }

    private static CompoundTag snapshot(ComputerDesk desk, UUID player) {
        var data = new CompoundTag();
        desk.write(player, data);
        return data.getCompound("Desktop");
    }

    private static CompoundTag window(String id) {
        var w = new CompoundTag();
        w.putString("Id", "kuayue:" + id);
        w.putUUID("Mount", UUID.randomUUID());
        w.putInt("X", 80);
        w.putInt("Y", 90);
        return w;
    }

    @Test
    void requestKeysCannotCrossAttachmentsAndForegroundIsShared() {
        var a = UUID.randomUUID();
        var b = UUID.randomUUID();
        var desk = new ComputerDesk();
        desk.enter(a);
        var view = new CompoundTag();
        view.putString("User", "甲");
        var first = desk.view(a).attachment;
        assertTrue(first.consume(first.id(), 1));
        desk.apply(DesktopCommands.between(new CompoundTag(), view));
        view.putString("User", "乙");
        desk.enter(b);
        var second = desk.view(b).attachment;
        assertTrue(second.consume(second.id(), 1));
        assertFalse(first.consume(first.id(), 1));
        assertFalse(first.consume(second.id(), 2));
        assertEquals("甲", snapshot(desk, b).getString("User"));
        desk.foreground("DESIGN");
        assertThrows(IllegalArgumentException.class, () -> desk.apply(new ListTag()));
        desk.menu(a, 42);
        desk.menu(b, 7);
        desk.leave(a);
        assertEquals(-1, desk.menu(a));
        assertEquals(7, desk.menu(b));
        assertEquals("DESIGN", desk.foreground());
        desk.foreground("");
        desk.enter(a);
        var reopened = desk.view(a).attachment;
        assertFalse(reopened.consume(first.id(), 2));
        assertTrue(reopened.consume(reopened.id(), 1));
        assertEquals("甲", snapshot(desk, a).getString("User"));
    }

    @Test
    void shellAndLargeTerminalDraftAreIndependentOfOtherWindows() {
        var desktop = new CompoundTag();
        desktop.putString("User", "甲");
        var list = new ListTag();
        var window = window("cmd");
        var controls = new CompoundTag();
        controls.putString("input", "edit log.txt");
        window.put("Navigation", controls);
        var buffer = new ListTag();
        for (int i = 0; i < 90; i++) buffer.add(StringTag.valueOf("a".repeat(2048)));
        window.put("Buffer", buffer);
        list.add(window);
        desktop.put("Windows", list);
        var base = DesktopCommands.apply(new CompoundTag(), DesktopCommands.between(new CompoundTag(), desktop));
        buffer.add(StringTag.valueOf("end"));
        var edit = DesktopCommands.between(base, desktop);
        var updated = DesktopCommands.apply(base, edit);
        assertEquals(91, updated.getList("Windows", 10).getCompound(0).getList("Buffer", 8).size());
        assertThrows(IllegalArgumentException.class, () -> DesktopCommands.apply(updated, edit));
        window.remove("Buffer");
        var closed = DesktopCommands.apply(updated, DesktopCommands.between(updated, desktop));
        assertFalse(closed.getList("Windows", 10).getCompound(0).contains("Buffer"));
        controls.putString("input", "z".repeat(2049));
        assertThrows(IllegalArgumentException.class, () -> DesktopCommands.apply(closed, DesktopCommands.between(closed, desktop)));
    }

    @Test
    void duplicateWindowIdentityCannotShareAnInputTarget() {
        var desktop = new CompoundTag();
        desktop.putString("User", "甲");
        var list = new ListTag();
        var game = window("snake");
        var other = window("minefield");
        other.putUUID("Mount", game.getUUID("Mount"));
        list.add(game);
        list.add(other);
        desktop.put("Windows", list);
        assertThrows(IllegalArgumentException.class, () ->
                DesktopCommands.apply(new CompoundTag(), DesktopCommands.between(new CompoundTag(), desktop)));
    }

    @Test
    void differentWindowsMergeButReopenedWindowRejectsLateDrags() {
        var initial = new CompoundTag();
        initial.putString("User", "甲");
        var list = new ListTag();
        list.add(window("notepad"));
        list.add(window("paint"));
        initial.put("Windows", list);
        var base = DesktopCommands.apply(new CompoundTag(), DesktopCommands.between(new CompoundTag(), initial));
        var a = base.copy();
        var b = base.copy();
        a.getList("Windows", 10).getCompound(0).putInt("X", 1800);
        b.getList("Windows", 10).getCompound(1).putInt("Y", 300);
        var move = DesktopCommands.between(base, a);
        assertEquals(1, move.size());
        var merged = DesktopCommands.apply(DesktopCommands.apply(base, move), DesktopCommands.between(base, b));
        assertEquals(1800, merged.getList("Windows", 10).getCompound(0).getInt("X"));
        assertEquals(300, merged.getList("Windows", 10).getCompound(1).getInt("Y"));
        var next = merged.copy();
        next.getList("Windows", 10).set(0, window("notepad"));
        var reopened = DesktopCommands.apply(merged, DesktopCommands.between(merged, next));
        assertThrows(IllegalArgumentException.class, () -> DesktopCommands.apply(reopened, move));
    }

    @Test
    void requestKeysHaveNoEffectOnTheSharedDesktopRevision() throws Exception {
        var desk = new ComputerDesk();
        var a = UUID.randomUUID();
        var b = UUID.randomUUID();
        desk.enter(a);
        desk.enter(b);
        var first = desk.view(a);
        var second = desk.view(b);
        var command = new CompoundTag();
        command.putString("Op", "operate");
        assertNotNull(first.read(first.attachment.id(), 8001, command));
        desk.apply(new ListTag());
        assertNotNull(second.read(second.attachment.id(), 6, command));
        desk.apply(new ListTag());
        assertNull(first.read(first.attachment.id(), 8001, command));
        for (var viewer : List.of(a, b)) {
            var view = new CompoundTag();
            desk.write(viewer, view);
            assertEquals(2, view.getLong("Revision"));
            assertFalse(view.contains("Through"));
        }
    }

    @Test
    void largeChineseTextIsPaged() throws Exception {
        var scene = new CompoundTag();
        var random = new Random(18);
        StringBuilder text = new StringBuilder();
        for (int i = 0; i < 16000; i++) text.append((char) (0x4e00 + random.nextInt(20000)));
        scene.putString("Text", text.toString());
        assertPaged(scene);
    }

    static void assertPaged(CompoundTag scene) throws Exception {
        var parts = new ArrayList<CompoundTag>();
        SharedFrames.encode(scene).send(parts::add);
        assertTrue(parts.size() > 1);
        var receiver = new SharedFrames.Receiver();
        for (var part : parts) {
            assertTrue(part.getByteArray("Bytes").length <= SharedFrames.PART);
            var result = receiver.accept(part);
            if (part == parts.getLast()) assertEquals(scene, result);
            else assertNull(result);
        }
    }

    @Test
    void changesToUnrelatedFilesMergeAndStaleEditCannotResurrectRemovedEntry() throws Exception {
        var gson = new com.google.gson.Gson();
        var a = new KuaYueFiles.Entry("a", "desktop", "a", KuaYueFiles.Kind.TEXT, "one", "");
        var b = new KuaYueFiles.Entry("b", "desktop", "b", KuaYueFiles.Kind.TEXT, "two", "");
        byte[] first = gson.toJson(List.of(a)).getBytes(java.nio.charset.StandardCharsets.UTF_8);
        byte[] both = gson.toJson(List.of(a,b)).getBytes(java.nio.charset.StandardCharsets.UTF_8);
        var add = DesktopFiles.changes(first, both);
        var remove = DesktopFiles.changes(first, new byte[0]);
        var result = DesktopFiles.apply(DesktopFiles.apply(first, remove), add);
        assertEquals(b, KuaYueFiles.validateDesktop(result).get("b"));
        assertFalse(KuaYueFiles.validateDesktop(result).containsKey("a"));
        assertThrows(java.io.IOException.class, () -> DesktopFiles.apply(result, remove));
    }
}
