package cn.kycraft.kuayue.storage;

import static org.junit.jupiter.api.Assertions.*;

import java.nio.file.Path;
import java.util.UUID;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicLong;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class DiskCapacityTest {
    @Test
    void capacityIncludesHiddenFilesAndSurvivesReopenAndConfigChanges(@TempDir Path root) throws Exception {
        var id = UUID.randomUUID();
        var limit = new AtomicLong(10);
        try (var disk = new PathWorkVolume(id, root, limit::get)) {
            disk.write("系统/桌面", new byte[6]);
            var app = disk.excludingRoots("系统");
            app.write("文件", new byte[4]);
            assertThrows(VfsWorkVolume.Full.class, () -> app.write("文件", new byte[5]));
            assertEquals(4, disk.read("文件").length);
        }
        try (var disk = new PathWorkVolume(id, root, limit::get)) {
            assertThrows(VfsWorkVolume.Full.class, () -> disk.write("新建", new byte[1]));
            limit.set(5);
            disk.write("文件", new byte[3]);
            disk.delete("系统/桌面");
            disk.write("文件", new byte[5]);
            limit.set(0);
            disk.write("新建", new byte[20]);
            limit.set(10);
            assertThrows(VfsWorkVolume.Full.class, () -> disk.write("文件", new byte[6]));
        }
    }

    @Test
    void batchUsesNetChangeAndRejectsBeforeReplacingAnyFile(@TempDir Path root) throws Exception {
        try (var disk = new PathWorkVolume(UUID.randomUUID(), root, () -> 10L)) {
            disk.write("输出/原件", new byte[10]);
            var batch = new WorkFiles();
            batch.put("新增", new byte[8]);
            batch.put("原件", new byte[3]);
            assertThrows(VfsWorkVolume.Full.class, () -> disk.publish("输出", batch));
            assertEquals(10, disk.read("输出/原件").length);
            assertFalse(disk.paths().contains("输出/新增"));
            batch.put("原件", new byte[2]);
            disk.publish("输出", batch);
            assertEquals(2, disk.read("输出/原件").length);
            assertEquals(8, disk.read("输出/新增").length);
        }
    }

    @Test
    void twoViewsCannotBothTakeTheLastSpace(@TempDir Path root) throws Exception {
        try (var disk = new PathWorkVolume(UUID.randomUUID(), root, () -> 5L);
             var pool = Executors.newFixedThreadPool(2)) {
            var ready = new CyclicBarrier(2);
            Callable<Boolean> write = () -> {
                var view = disk.excludingRoots("系统");
                ready.await();
                try {
                    view.write(UUID.randomUUID().toString(), new byte[4]);
                    return true;
                } catch (VfsWorkVolume.Full full) {
                    return false;
                }
            };
            var a = pool.submit(write);
            var b = pool.submit(write);
            assertNotEquals(a.get(), b.get());
            assertEquals(1, disk.paths().size());
        }
    }
}
