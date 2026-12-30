package cn.kycraft.kuayue.content.booking.client;

import static org.junit.jupiter.api.Assertions.*;

import net.minecraft.nbt.CompoundTag;
import org.junit.jupiter.api.Test;

class WindowBoundsTest {
    @Test
    void maximizeAndResizeKeepSharedLogicalRestorePosition() {
        var a = new KuaYueDesktop.WindowBounds();
        a.layout(new KuaYueDesktop.Viewport(1, 5, 3), 0, 0);
        a.remember(37.5f, 83.25f);
        a.toggleMaximized();
        var state = new CompoundTag();
        a.capture(state);
        var b = new KuaYueDesktop.WindowBounds();
        b.follow(state);
        b.layout(new KuaYueDesktop.Viewport(2, 8, 11), 0, 0);
        assertEquals(8, b.x());
        assertEquals(11, b.y());
        b.toggleMaximized();
        assertEquals(73, b.x());
        assertEquals(171.5, b.y());
        b.layout(new KuaYueDesktop.Viewport(1, 5, 3), 7, 7);
        assertEquals(37.5, b.x());
        assertEquals(83.25, b.y());
    }
}
