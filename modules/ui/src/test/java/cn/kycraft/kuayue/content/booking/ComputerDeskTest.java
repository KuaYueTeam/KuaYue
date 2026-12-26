package cn.kycraft.kuayue.content.booking;

import static org.junit.jupiter.api.Assertions.*;

import java.util.*;
import net.minecraft.nbt.*;
import net.minecraft.core.BlockPos;
import org.junit.jupiter.api.Test;

class ComputerDeskTest {
    @Test
    void activeUsersSeeOneForegroundAndStaleChangesNeverReplaceIt() {
        var a = UUID.randomUUID();
        var b = UUID.randomUUID();
        var desk = new ComputerDesk();
        desk.enter(a);
        var view = new CompoundTag();
        view.putString("User", "甲");
        assertTrue(desk.change(a, 0, view));
        view.putString("User", "乙");
        desk.enter(b);
        var tag = new CompoundTag();
        desk.write(tag);
        assertEquals("甲", tag.getCompound("Desktop").getString("User"));
        assertFalse(desk.change(b, 0, view));
        desk.foreground("DESIGN");
        assertFalse(desk.change(b, desk.revision(), view));
        desk.menu(a, 42);
        desk.menu(b, 7);
        desk.leave(a);
        assertEquals(-1, desk.menu(a));
        assertEquals(7, desk.menu(b));
        assertEquals("DESIGN", desk.foreground());
        desk.foreground("");
        assertFalse(desk.change(a, desk.revision(), view));
        assertTrue(desk.change(b, desk.revision(), view));
    }

    @Test
    void largeChineseTextIsPaged() throws Exception {
        var scene = new CompoundTag();
        scene.putString("Text", "图".repeat(16000));
        var parts = new ArrayList<CompoundTag>();
        ComputerNetwork.sendScene(BlockPos.ZERO, UUID.randomUUID(), 17, scene, parts::add);
        assertTrue(parts.size() > 1);
        assertTrue(parts.getFirst().getBoolean("First"));
        assertTrue(parts.getLast().getBoolean("Last"));
        var bytes = new java.io.ByteArrayOutputStream();
        for (var part : parts) {
            assertTrue(part.getByteArray("Data").length <= ComputerNetwork.CHUNK);
            bytes.writeBytes(part.getByteArray("Data"));
        }
        assertEquals(scene, NbtIo.read(new java.io.DataInputStream(
                new java.io.ByteArrayInputStream(bytes.toByteArray())), NbtAccounter.create(2L << 20)));
    }
}
