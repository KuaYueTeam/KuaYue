package cn.kycraft.kuayue.content.booking;

import static org.junit.jupiter.api.Assertions.*;

import java.util.UUID;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import org.junit.jupiter.api.Test;

class DesktopGamesTest {
    private final DesktopGames games = new DesktopGames();
    private final UUID mount = UUID.randomUUID();

    private CompoundTag desktop(String name, boolean active, UUID id) {
        var window = new CompoundTag();
        window.putString("Id", "kuayue:" + name);
        window.putUUID("Mount", id);
        window.putBoolean("Active", active);
        var settings = new CompoundTag();
        settings.putIntArray("mine.layout", new int[]{1, 16, 16, 40});
        window.put("Navigation", settings);
        var windows = new ListTag();
        windows.add(window);
        var desktop = new CompoundTag();
        desktop.put("Windows", windows);
        return desktop;
    }

    private CompoundTag frame() {
        var state = new CompoundTag();
        games.write(state);
        return state.getCompound(mount.toString());
    }

    @Test void onlyOneClockAdvancesTheActiveBoard() {
        var desktop = desktop("snake", true, mount);
        games.follow(desktop);
        assertEquals(200, frame().getIntArray("Snake")[0]);
        assertTrue(games.input(mount, "toggle", new int[0]));
        for (int i = 0; i < 5; i++) assertFalse(games.tick());
        games.follow(desktop.copy());
        assertTrue(games.tick());
        assertEquals(201, frame().getIntArray("Snake")[0]);
        games.follow(desktop("snake", false, mount));
        assertFalse(games.running());
        assertFalse(games.input(mount, "restart", new int[0]));
        games.follow(desktop);
        assertEquals(201, frame().getIntArray("Snake")[0]);
        games.follow(new CompoundTag());
        assertTrue(frame().isEmpty());
        assertFalse(games.input(mount, "toggle", new int[0]));
    }

    @Test void minefieldSharesFacesAndKeepsUnrevealedMinesPrivate() {
        var desktop = desktop("minefield", true, mount);
        games.follow(desktop);
        assertEquals(40, KuaYueMinefield.read(frame()).remaining());
        assertFalse(games.input(mount, "board", new int[]{3, 10, 10, 900}));
        assertTrue(games.input(mount, "mark", new int[]{255, 1}));
        assertTrue(games.input(mount, "open", new int[]{0, 0}));
        games.follow(desktop.copy());
        var view = KuaYueMinefield.read(frame());
        assertEquals(39, view.remaining());
        assertEquals(KuaYueMinefield.Cover.FLAGGED, view.cover(255));
        assertEquals(KuaYueMinefield.Cover.OPEN, view.cover(0));
        assertEquals(KuaYueMinefield.Status.PLAYING, view.status());
        for (int i = 0; i < 256; i++) assertFalse(view.mine(i));
        games.follow(desktop("minefield", true, UUID.randomUUID()));
        assertTrue(frame().isEmpty());
        assertFalse(games.input(mount, "open", new int[]{1, 0}));
    }
}
