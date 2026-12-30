package cn.kycraft.kuayue.content.booking;

import cn.kycraft.lattice.core.ui.SharedAttachment;
import cn.kycraft.lattice.core.ui.SharedFrames;
import net.minecraft.nbt.*;

import java.util.*;

/** The machine owns its desktop and the foreground application independently of viewer lifetime. */
final class ComputerDesk {
    static final class View {
        final SharedAttachment attachment = new SharedAttachment();
        final SharedFrames.Receiver commands = new SharedFrames.Receiver(10 << 20, 32L << 20);
        private long assembling, completed;
        int menu = -1;

        CompoundTag read(UUID id, long key, CompoundTag part) throws java.io.IOException {
            if (!attachment.id().equals(id) || key <= 0) return null;
            if (assembling != key) {
                commands.reset();
                assembling = key;
            }
            var command = commands.accept(part);
            if (command == null || !attachment.consume(id, key)) return null;
            completed = key;
            assembling = 0;
            return command;
        }
    }

    private final Map<UUID, View> viewers = new LinkedHashMap<>();
    final DesktopGames games = new DesktopGames();
    private CompoundTag desktop = new CompoundTag();
    private boolean powered;
    private boolean shutDown;
    private long revision;
    private long application;
    private String foreground = "";
    ComputerPreview preview;
    private String scanName = "";
    private int scanPage = -1;

    // The selected scan belongs to the disk. The filename and viewport live only
    // for this opening of the scanner and survive individual viewers leaving.
    void scanner(String name, Integer page) {
        if (!foreground.equals("SCANNER")) throw new IllegalArgumentException("扫描窗口已关闭");
        if (name != null) {
            if (name.length() > 64 || name.chars().anyMatch(Character::isISOControl))
                throw new IllegalArgumentException("扫描件名称无效");
            scanName = name;
        }
        if (page != null) scanPage = Math.max(-1, page);
    }

    void enter(UUID player) {
        powered = true;
        shutDown = false;
        viewers.put(player, new View());
    }

    void powerOff() {
        powered = false;
        shutDown = true;
        desktop = new CompoundTag();
        games.follow(desktop);
        viewers.clear();
        revision++;
        foreground("");
    }

    // Chunk observers get only the public face of the CRT. Never send a viewer attachment,
    // user identity, typed text, disk entries or a window's private document to bystanders.
    CompoundTag display() {
        var result = new CompoundTag();
        if (shutDown) result.putBoolean("Off", true);
        if (!powered) return result;
        result.putBoolean("Powered", true);
        if (preview != null) result.putUUID("Screen", preview.id);
        result.putBoolean("Booted", desktop.getBoolean("Booted"));
        result.putBoolean("Create", desktop.getBoolean("Create"));
        if (!desktop.getString("User").isEmpty()) {
            result.putBoolean("Desktop", true);
            result.putBoolean("Start", desktop.getBoolean("Start"));
            result.putBoolean("Programs", desktop.getBoolean("Programs"));
        }
        return result;
    }

    // Reloading a running machine returns to logon without restoring an authenticated operator.
    void restorePower(CompoundTag tag) {
        powered = tag.getBoolean("Powered");
        shutDown = tag.getBoolean("Off");
        if (powered) desktop.putBoolean("Booted", true);
    }

    void leave(UUID player) {
        viewers.remove(player);
        if (preview != null) preview.leave(player);
    }
    boolean watching(UUID player) { return viewers.containsKey(player); }
    Collection<UUID> viewers() { return List.copyOf(viewers.keySet()); }
    View view(UUID player) { return viewers.get(player); }
    int menu(UUID player) { return watching(player) ? view(player).menu : -1; }
    void menu(UUID player, int id) { if (watching(player)) view(player).menu = id; }

    String foreground() { return foreground; }
    long revision() { return revision; }
    long application() { return application; }
    void foreground(String app) {
        foreground = app;
        preview = app.isEmpty() ? null : new ComputerPreview();
        scanPage = -1;
        scanName = "";
        application++;
    }

    void header(UUID player, CompoundTag tag) {
        var access = view(player).attachment;
        tag.putUUID("View", access.id());
        tag.putLong("Completed", view(player).completed);
        tag.putLong("Revision", revision);
        tag.putLong("Application", application);
        tag.putString("Foreground", foreground);
        if (preview != null) tag.putUUID("Screen", preview.id);
        if (foreground.equals("SCANNER")) {
            tag.putString("ScanName", scanName);
            tag.putInt("ScanPage", scanPage);
        }
    }

    void write(UUID player, CompoundTag tag) {
        header(player, tag);
        tag.put("Desktop", desktop.copy());
        games.write(tag);
    }

    void apply(ListTag commands) {
        if (!foreground.isEmpty()) throw new IllegalArgumentException("应用正在运行");
        desktop = DesktopCommands.apply(desktop, commands);
        games.follow(desktop);
        revision++;
    }
}
