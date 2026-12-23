package cn.kycraft.kuayue.content.scheduling.dmis;

import static org.junit.jupiter.api.Assertions.*;

import cn.kycraft.kuayue.storage.*;

import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;

import org.junit.jupiter.api.Test;

import java.util.*;
import java.util.function.Supplier;

class DeskLoginTest {
    record Computer(List<ServerRacks.Rack> racks, UUID selectedRack) implements Workstation {
        public boolean connected() {
            return true;
        }

        public boolean valid(ServerPlayer player) {
            return true;
        }

        public WorkVolume volume() {
            throw new UnsupportedOperationException();
        }

        public String selectedScan() {
            return "";
        }

        public List<String> scans() {
            return List.of();
        }

        public byte[] scan() {
            throw new UnsupportedOperationException();
        }

        public void selectScan(String path) {
            throw new UnsupportedOperationException();
        }

        public Reader reader() {
            return null;
        }

        public void printSheets(int count, Supplier<List<ItemStack>> job) {
            throw new UnsupportedOperationException();
        }
    }

    @Test
    void loginDisplaysOnlyWiredCabinetsAndSelectionSurvivesReordering() {
        var all = new ServerRacks();
        var user = UUID.randomUUID();
        var a = all.place(BlockPos.ZERO, user, null);
        var b = all.place(BlockPos.ZERO.north(), user, null);
        var c = all.place(BlockPos.ZERO.south(), user, null);
        a.install("dmis");
        a.power("dmis", true);
        b.install("dmis");
        var pc = new Computer(List.of(a, b), a.id());
        assertTrue(WiredStations.needsChoice(pc));
        var choices = DeskConnection.choices(pc);
        assertEquals(2, choices.size());
        assertTrue(choices.getFirst().label().contains("运行"));
        assertTrue(choices.getLast().label().contains("停止"));
        assertNotEquals(choices.getFirst().label(), choices.getLast().label());
        String longName = "京广高铁南段中心调度服务器一号机柜";
        a.rename(longName);
        b.rename(longName);
        var renamed = DeskConnection.choices(pc);
        assertEquals(longName, renamed.getFirst().name());
        assertEquals(longName, renamed.getLast().name());
        assertNotEquals(renamed.getFirst().position(), renamed.getLast().position());
        assertEquals(choices.getFirst().id(), renamed.getFirst().id());
        assertEquals(
                b,
                WiredStations.selected(
                        new Computer(List.of(b, a), a.id()), choices.getLast().id()));
        assertThrows(IllegalArgumentException.class, () -> WiredStations.selected(pc, c.id()));
        assertEquals(a.id(), pc.selectedRack());
    }

    @Test
    void removingTheSelectedWireCannotSilentlyRedirectAStation() {
        var all = new ServerRacks();
        var a = all.place(BlockPos.ZERO, UUID.randomUUID(), null);
        var original = new Computer(List.of(a), null);
        assertFalse(WiredStations.needsChoice(original));
        assertSame(a, WiredStations.selected(original, null));
        var b = all.place(BlockPos.ZERO.north(), UUID.randomUUID(), null);
        var swapped = new Computer(List.of(b), a.id());
        assertTrue(WiredStations.needsChoice(swapped));
        assertThrows(IllegalArgumentException.class, () -> WiredStations.selected(swapped, null));
        assertThrows(IllegalArgumentException.class, () -> WiredStations.selected(swapped, a.id()));
        assertSame(b, WiredStations.selected(swapped, b.id()));
    }

    @Test
    void statementAndNeighbourValidationEnforcesBounds() {
        assertTrue(
                DeskConnection.formatStatement("乙站", List.of("速报表", "G123", "Ⅰ", "正常"))
                        .contains("速报表"));
        assertThrows(
                IllegalArgumentException.class,
                () -> DeskConnection.formatStatement("乙站", List.of("速报表")));
        assertThrows(
                IllegalArgumentException.class,
                () ->
                        DeskConnection.formatStatement(
                                "乙站", List.of("速报表", "G123", "Ⅰ", "正常", "多余")));
        assertThrows(
                IllegalArgumentException.class,
                () ->
                        DeskConnection.formatStatement(
                                "乙站", List.of("速报表", "G123", "Ⅰ", "x".repeat(400))));

        assertTrue(
                DeskConnection.formatNeighbour("乙站", List.of("1", "G123", "预告"))
                        .contains("G123"));
        assertThrows(
                IllegalArgumentException.class,
                () -> DeskConnection.formatNeighbour("乙站", List.of("1", "G123")));
        assertThrows(
                IllegalArgumentException.class,
                () ->
                        DeskConnection.formatNeighbour(
                                "乙站", List.of("1", "G123", "x".repeat(400))));
    }

    @Test
    void windowOrdersKeepsUnsignedWithinLimit() {
        var all = new LinkedHashMap<UUID, Map<String, DeskConnection.Status>>();
        var unsigned = new ArrayList<UUID>();
        for (int i = 0; i < 300; i++) {
            var id = UUID.randomUUID();
            boolean isUnsigned = i < 5;
            if (isUnsigned) unsigned.add(id);
            all.put(
                    id,
                    Map.of(
                            "乙站",
                            new DeskConnection.Status(
                                    1000L + i,
                                    0,
                                    0,
                                    1000L + i,
                                    isUnsigned ? 0 : 2000L + i,
                                    isUnsigned ? "" : "乙",
                                    true)));
        }
        var windowed = DeskConnection.windowOrders(all);
        assertEquals(256, windowed.size());
        for (var id : unsigned) assertTrue(windowed.containsKey(id));
    }
}
