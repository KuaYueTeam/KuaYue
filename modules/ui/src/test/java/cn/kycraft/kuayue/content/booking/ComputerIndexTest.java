package cn.kycraft.kuayue.content.booking;

import static org.junit.jupiter.api.Assertions.*;

import java.util.*;
import net.minecraft.nbt.*;
import org.junit.jupiter.api.Test;

class ComputerIndexTest {
    @Test
    void largeDiskCanBeListedInBoundedPacketsWithoutLosingEntries() throws Exception {
        var paths = new ArrayList<String>();
        for (int i = 0; i < 25000; i++) paths.add("测绘图纸/甲站图纸" + i + ".nbt");
        paths.add("系统/桌面");
        for (boolean usb : List.of(true, false)) {
            var scene = new CompoundTag();
            scene.put("Files", ComputerNetwork.index(paths, usb));
            ComputerDeskTest.assertPaged(scene);
            assertEquals(usb ? paths : paths.subList(0, paths.size() - 1),
                    scene.getList("Files", Tag.TAG_STRING).stream().map(Tag::getAsString).toList());
        }
    }
}
