package cn.kycraft.kuayue.content.booking;

import static org.junit.jupiter.api.Assertions.*;

import java.util.*;
import net.minecraft.nbt.*;
import org.junit.jupiter.api.Test;

class ComputerIndexTest {
    @Test
    void largeDiskCanBeListedInBoundedPacketsWithoutLosingEntries() {
        var paths = new ArrayList<String>();
        for (int i = 0; i < 25000; i++) paths.add("测绘图纸/甲站图纸" + i + ".nbt");
        paths.add("系统/桌面");
        for (boolean usb : List.of(true, false)) {
            var pages = new ArrayList<ListTag>();
            ComputerNetwork.sendIndex(paths, usb, pages::add);
            assertTrue(pages.size() > 1);
            for (var page : pages)
                assertTrue(page.stream().mapToInt(t -> 4 + t.getAsString().length() * 3).sum() <= 450000);
            assertEquals(usb ? paths : paths.subList(0, paths.size() - 1),
                    pages.stream().flatMap(Collection::stream).map(Tag::getAsString).toList());
        }
    }
}
