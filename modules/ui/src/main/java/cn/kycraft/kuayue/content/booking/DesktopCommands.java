package cn.kycraft.kuayue.content.booking;

import net.minecraft.nbt.*;
import net.minecraft.resources.ResourceLocation;

import java.util.*;

/**
 * Actions for the custom CRT desktop. The UI adapter describes its local gesture as a command
 * against a particular window mount. The physical computer applies commands in arrival order.
 * All methods run on the owning game thread. Callers retain their input tags.
 */
public final class DesktopCommands {
    private DesktopCommands() {}

    private enum Action {
        LOGIN("Booted", "User"), MENU("Start", "Programs", "Create", "Shell"), ICONS("Files", "Shortcuts"),
        OPEN(), CLOSE(), ACTIVATE(), MINIMIZE("Min"), MOVE("X", "Y"), MAXIMIZE("Max"),
        BROWSE("Folder", "Row", "Selection", "Disks"), WEB("Page"), VIEW("Navigation"),
        EDIT("Entry", "Text", "Dirty", "Cursor", "Anchor", "First", "Buffer"), DRAW("Entry", "Image", "Dirty", "Ink");

        final List<String> fields;
        Action(String... fields) { this.fields = List.of(fields); }

        CompoundTag read(CompoundTag source) {
            var result = new CompoundTag();
            for (String field : fields) if (source.contains(field)) result.put(field, source.get(field).copy());
            return result;
        }
    }

    private static Map<String, CompoundTag> windows(CompoundTag desktop) {
        var result = new LinkedHashMap<String, CompoundTag>();
        for (var element : desktop.getList("Windows", Tag.TAG_COMPOUND)) {
            var window = (CompoundTag) element;
            result.put(window.getString("Id"), window);
        }
        return result;
    }

    private static CompoundTag command(Action action, CompoundTag window) {
        var tag = action.read(window);
        tag.putString("Action", action.name());
        if (window.hasUUID("Mount")) {
            tag.putUUID("Mount", window.getUUID("Mount"));
            tag.putString("Id", window.getString("Id"));
        }
        return tag;
    }

    private static void delta(ListTag operations, Action action, CompoundTag old, CompoundTag next) {
        if (action.read(old).equals(action.read(next))) return;
        var op = command(action, next);
        if (action == Action.EDIT || action == Action.DRAW)
            op.put("Expected", draft(old));
        operations.add(op);
    }

    private static CompoundTag draft(CompoundTag state) {
        var tag = new CompoundTag();
        tag.putString("Entry", state.getString("Entry"));
        tag.putString("Text", state.getString("Text"));
        if (state.contains("Buffer")) tag.put("Buffer", state.getList("Buffer", Tag.TAG_STRING).copy());
        tag.putByteArray("Image", state.getByteArray("Image").clone());
        return tag;
    }

    /** Produce only the operations changed by a local input or application update, in dependency order. */
    public static ListTag between(CompoundTag before, CompoundTag after) {
        var changes = new ListTag();
        delta(changes, Action.LOGIN, before, after);
        delta(changes, Action.MENU, before, after);
        delta(changes, Action.ICONS, before, after);
        var old = windows(before);
        var next = windows(after);
        for (var entry : old.entrySet()) {
            var current = next.get(entry.getKey());
            if (current == null || !Objects.equals(entry.getValue().get("Mount"), current.get("Mount")))
                changes.add(command(Action.CLOSE, entry.getValue()));
        }
        for (var window : next.values()) {
            var prior = old.get(window.getString("Id"));
            if (prior == null || !Objects.equals(prior.get("Mount"), window.get("Mount"))) {
                changes.add(command(Action.OPEN, window));
                prior = new CompoundTag();
            }
            for (Action action : List.of(Action.MINIMIZE, Action.MOVE, Action.MAXIMIZE, Action.BROWSE, Action.WEB, Action.VIEW))
                delta(changes, action, prior, window);
            if (window.contains("Text") || window.contains("Buffer") || prior.contains("Buffer"))
                delta(changes, Action.EDIT, prior, window);
            if (window.contains("Image")) delta(changes, Action.DRAW, prior, window);
        }
        var active = next.values().stream().filter(t -> t.getBoolean("Active")).findFirst().orElse(null);
        var previous = old.values().stream().filter(t -> t.getBoolean("Active")).findFirst().orElse(null);
        if (!Objects.equals(previous == null ? null : previous.get("Mount"), active == null ? null : active.get("Mount")))
            changes.add(command(Action.ACTIVATE, active == null ? new CompoundTag() : active));
        return changes;
    }

    /**
     * Apply a batch to a private copy. Invalid, stale and conflicting operations reject the batch
     * before publication. The returned desktop is a complete, independently owned state.
     */
    public static CompoundTag apply(CompoundTag current, ListTag operations) {
        if (operations.size() > 1024) throw new IllegalArgumentException("桌面操作过多");
        var result = current.copy();
        var windows = windows(result);
        for (var raw : operations) {
            var op = (CompoundTag) raw;
            var action = Action.valueOf(op.getString("Action"));
            var id = op.getString("Id");
            var target = windows.get(id);
            if (action == Action.OPEN) {
                if (target != null || !op.hasUUID("Mount") || id.length() > 160
                        || windows.values().stream().anyMatch(w -> w.getUUID("Mount").equals(op.getUUID("Mount")))
                        || ResourceLocation.tryParse(id) == null || !id.startsWith("kuayue:") || windows.size() >= 128)
                    throw new IllegalArgumentException("窗口标识无效");
                var window = new CompoundTag();
                window.putString("Id", id);
                window.putUUID("Mount", op.getUUID("Mount"));
                windows.put(id, window);
                continue;
            }
            if (action == Action.LOGIN || action == Action.ICONS || action == Action.MENU) target = result;
            else if (!(action == Action.ACTIVATE && id.isEmpty())
                    && (target == null || !op.hasUUID("Mount") || !target.getUUID("Mount").equals(op.getUUID("Mount"))))
                throw new IllegalArgumentException("窗口已关闭");
            switch (action) {
                case CLOSE -> windows.remove(id);
                case ACTIVATE -> {
                    windows.values().forEach(w -> w.putBoolean("Active", false));
                    if (target != null) {
                        target.putBoolean("Min", false);
                        target.putBoolean("Active", true);
                        windows.remove(id);
                        windows.put(id, target);
                    }
                }
                default -> {
                    if ((action == Action.EDIT || action == Action.DRAW)
                            && !draft(target).equals(op.getCompound("Expected")))
                        throw new IllegalArgumentException("草稿已被其他操作员修改");
                    if (action == Action.MINIMIZE && op.getBoolean("Min")) target.putBoolean("Active", false);
                    for (String field : action.fields) {
                        target.remove(field);
                        if (op.contains(field)) target.put(field, checked(field, op.get(field)));
                    }
                }
            }
        }
        var list = new ListTag();
        if (!result.getString("User").isEmpty()) list.addAll(windows.values());
        result.put("Windows", list);
        if (result.sizeInBytes() > 4 << 20) throw new IllegalArgumentException("桌面窗口资料过大");
        return result;
    }

    private static Tag checked(String key, Tag tag) {
        boolean valid = switch (key) {
            case "User", "Folder", "Page", "Entry", "Text" -> tag instanceof StringTag
                    && tag.getAsString().length() <= (key.equals("User") ? 24 : 20000);
            case "Shell", "Navigation" -> tag instanceof CompoundTag view
                    && new cn.kycraft.lattice.core.ui.SharedFields().apply(view);
            case "Buffer" -> tag instanceof ListTag chunks && chunks.size() <= 1024
                    && (chunks.isEmpty() || chunks.getElementType() == Tag.TAG_STRING)
                    && chunks.stream().allMatch(chunk -> chunk.getAsString().length() <= 2048);
            case "Image" -> tag instanceof ByteArrayTag bytes && bytes.size() <= 256 << 10;
            case "X", "Y" -> tag instanceof IntTag i && Math.abs((long) i.getAsInt()) <= 1024 * 64;
            case "Row", "Cursor", "Anchor", "First", "Ink" -> tag instanceof IntTag;
            case "Selection", "Files", "Shortcuts" -> tag instanceof ListTag list
                    && (list.isEmpty() || list.getElementType() == Tag.TAG_STRING);
            default -> tag instanceof ByteTag;
        };
        if (!valid) throw new IllegalArgumentException("窗口参数无效 " + key);
        return tag.copy();
    }
}
