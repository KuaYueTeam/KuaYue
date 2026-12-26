package cn.kycraft.kuayue.content.booking;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.Base64;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;

/** The desktop directory is shared by the workstation. Only preview mode uses a local file. */
public final class KuaYueFiles {
    public static final String ROOT = "root";
    public static final String SYSTEM_DISK = "system_disk";
    public static final String FLOPPY_DRIVE = "floppy_drive";
    public static final String USB_DRIVE = "usb_drive";
    public static final long SYSTEM_DISK_CAPACITY = 50L * 1024 * 1024 * 1024;
    public static final String DESKTOP = "desktop";
    public static final String DOCUMENTS = "documents";
    public static final String RECYCLE = "recycle";
    private static final String REMOVED_SHORTCUTS = "removed_shortcuts";
    private static final String PLACED_SHORTCUTS = "placed_shortcuts";
    public static final List<Kind> CREATABLE_KINDS = List.of(Kind.DIRECTORY, Kind.TEXT, Kind.IMAGE);
    private static final Gson JSON = new GsonBuilder().setPrettyPrinting().create();

    public enum Kind {
        DIRECTORY("文件夹", "", "folder"), TEXT("文本文档", ".txt", "text"),
        IMAGE("画图文件", ".kyp", "paint"), RAIL("铁路数据", "", "program"), SHORTCUT("程序快捷方式", "", "program");
        public final String label;
        public final String extension;
        public final String icon;
        Kind(String label, String extension, String icon) {
            this.label = label;
            this.extension = extension;
            this.icon = icon;
        }
    }

    public record Entry(String id, String parent, String name, Kind kind, String content, String originalParent) { }
    public record ShortcutPosition(int column, int row) { }

    public interface Disk {
        byte[] desktop();
        List<String> paths();
        /** Total occupied bytes including system files, or -1 for a standalone desktop. */
        default long usedBytes() { return -1; }
        void write(byte[] bytes) throws IOException;
        default boolean usbPresent() { return false; }
        default String usbId() { return ""; }
        default List<String> usbPaths() { return List.of(); }
    }
    private static final String VFS = "vfs:";
    private static final String USB_VFS = "usb:";
    private final Disk disk;
    private final Path file;
    private Map<String, Entry> entries = new LinkedHashMap<>();
    private List<String> clipboard = List.of();
    private boolean cut;

    public KuaYueFiles(Path directory, String user) throws IOException {
        String key = Base64.getUrlEncoder().withoutPadding().encodeToString(user.getBytes(StandardCharsets.UTF_8));
        disk = null;
        file = directory.resolve(key + ".json");
        if (Files.exists(file)) reload();
        else entries = systemEntries();
    }

    public KuaYueFiles(Disk disk) throws IOException {
        this.disk = disk;
        this.file = null;
        reload();
    }

    private static LinkedHashMap<String, Entry> systemEntries() {
        var system = new LinkedHashMap<String, Entry>();
        system.put(ROOT, new Entry(ROOT, "", "我的电脑", Kind.DIRECTORY, "", ""));
        system.put(SYSTEM_DISK, new Entry(SYSTEM_DISK, ROOT, "C:", Kind.DIRECTORY, "", ""));
        system.put(FLOPPY_DRIVE, new Entry(FLOPPY_DRIVE, ROOT, "A:", Kind.DIRECTORY, "", ""));
        system.put(USB_DRIVE, new Entry(USB_DRIVE, ROOT, "E:", Kind.DIRECTORY, "", ""));
        system.put(DESKTOP, new Entry(DESKTOP, SYSTEM_DISK, "桌面", Kind.DIRECTORY, "", ""));
        system.put(DOCUMENTS, new Entry(DOCUMENTS, SYSTEM_DISK, "我的文档", Kind.DIRECTORY, "", ""));
        system.put(RECYCLE, new Entry(RECYCLE, "", "回收站", Kind.DIRECTORY, "", ""));
        system.put(REMOVED_SHORTCUTS, new Entry(REMOVED_SHORTCUTS, "", "", Kind.DIRECTORY, "", ""));
        system.put(PLACED_SHORTCUTS, new Entry(PLACED_SHORTCUTS, "", "", Kind.DIRECTORY, "", ""));
        return system;
    }

    public void reload() throws IOException {
        if (disk == null && !Files.exists(file)) return;
        var next = validateDesktop(disk == null ? Files.readAllBytes(file) : disk.desktop());
        if (disk != null) {
            mountPaths(next, SYSTEM_DISK, VFS, disk.paths());
            if (disk.usbPresent()) mountPaths(next, USB_DRIVE, USB_VFS, disk.usbPaths());
        }
        entries = next;
    }

    private static void mountPaths(Map<String, Entry> next, String rootId, String prefix, List<String> paths) {
        for (String path : paths) {
            String parent = rootId;
            String id = "";
            String[] parts = path.split("/");
            for (int i = 0; i < parts.length; ++i) {
                id += (i == 0 ? prefix : "/") + parts[i];
                var kind = i == parts.length - 1 ? Kind.RAIL : Kind.DIRECTORY;
                next.putIfAbsent(id, new Entry(id, parent, parts[i], kind, path, ""));
                parent = id;
            }
        }
    }

    public boolean usbPresent() { return disk != null && disk.usbPresent(); }
    public String usbId() { return disk == null ? "" : disk.usbId(); }
    public static boolean isUsbEntry(String id) { return id != null && id.startsWith(USB_VFS); }
    public static boolean isVfsEntry(String id) { return id != null && id.startsWith(VFS); }

    static Map<String, Entry> validateDesktop(byte[] desktop) throws IOException {
        try {
            var loaded = desktop.length == 0 ? new Entry[0]
                    : JSON.fromJson(new String(desktop, StandardCharsets.UTF_8), Entry[].class);
            if (loaded == null) throw new IOException("文件目录为空。");
            var next = systemEntries();
            for (var entry : loaded) {
                if (entry == null || entry.id() == null || entry.id().isBlank() || entry.kind() == null || entry.parent() == null
                        || entry.name() == null || entry.content() == null || entry.originalParent() == null
                        || entry.id().startsWith(VFS) || entry.id().startsWith(USB_VFS) || entry.kind() == Kind.RAIL
                        || next.putIfAbsent(entry.id(), entry) != null) throw new IOException("文件目录记录无效。");
            }
            for (var entry : loaded) {
                var visited = new java.util.HashSet<String>();
                var parent = entry;
                while (!system(parent.id())) {
                    if (visited.size() > 256 || !visited.add(parent.id())) throw new IOException("文件目录包含循环引用。");
                    parent = next.get(parent.parent());
                    if (parent == null || parent.kind() != Kind.DIRECTORY) throw new IOException("文件目录包含无效位置。");
                }
            }
            return next;
        } catch (com.google.gson.JsonParseException e) {
            throw new IOException("无法读取游戏内文件目录。", e);
        }
    }

    private void commit(Map<String, Entry> next) throws IOException {
        if (disk != null) {
            String json = JSON.toJson(next.values().stream().filter(e -> !system(e.id())).toList());
            disk.write(json.getBytes(StandardCharsets.UTF_8));
            entries = next;
            return;
        }
        Files.createDirectories(file.getParent());
        var temporary = Files.createTempFile(file.getParent(), "files-", ".tmp");
        try {
            Files.writeString(temporary, JSON.toJson(next.values().stream().filter(entry -> !system(entry.id())).toList()));
            try {
                Files.move(temporary, file, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
            } catch (AtomicMoveNotSupportedException e) {
                Files.move(temporary, file, StandardCopyOption.REPLACE_EXISTING);
            }
            entries = next;
        } finally {
            Files.deleteIfExists(temporary);
        }
    }

    public Entry entry(String id) { return entries.get(id); }

    public static boolean system(String id) {
        return (id != null && (id.startsWith(VFS) || id.startsWith(USB_VFS)))
                || ROOT.equals(id) || SYSTEM_DISK.equals(id) || FLOPPY_DRIVE.equals(id) || USB_DRIVE.equals(id)
                || DESKTOP.equals(id) || DOCUMENTS.equals(id) || RECYCLE.equals(id)
                || REMOVED_SHORTCUTS.equals(id) || PLACED_SHORTCUTS.equals(id);
    }

    public List<Entry> children(String parent) {
        return entries.values().stream().filter(entry -> entry.parent().equals(parent))
                .sorted(Comparator.comparing((Entry entry) -> entry.kind() != Kind.DIRECTORY)
                        .thenComparing(Entry::name, String.CASE_INSENSITIVE_ORDER)).toList();
    }

    public String location(String id) {
        var parts = new ArrayList<String>();
        for (var entry = entries.get(id); entry != null; entry = entries.get(entry.parent())) {
            if (SYSTEM_DISK.equals(entry.id()) || FLOPPY_DRIVE.equals(entry.id()) || USB_DRIVE.equals(entry.id())) {
                return entry.name() + "\\" + String.join("\\", parts.reversed());
            }
            parts.add(entry.name());
        }
        return String.join(" / ", parts.reversed());
    }

    public Entry resolveAddress(String address, String currentFolder) {
        String path = address.strip().replace('\\', '/');
        if (path.isEmpty()) return null;
        String[] parts = path.split("/");
        String current = path.startsWith("/") ? ROOT : currentFolder;
        int index = 0;
        if (parts.length == 0) return entry(ROOT);
        String first = parts[0].strip();
        String startingPoint = switch (first.toUpperCase(Locale.ROOT)) {
            case "C:" -> SYSTEM_DISK;
            case "A:" -> FLOPPY_DRIVE;
            case "E:" -> USB_DRIVE;
            case "我的电脑" -> ROOT;
            case "桌面" -> DESKTOP;
            case "我的文档" -> DOCUMENTS;
            case "回收站" -> RECYCLE;
            default -> null;
        };
        if (startingPoint != null) {
            current = startingPoint;
            index = 1;
        }
        for (; index < parts.length; index++) {
            String name = parts[index].strip();
            if (name.isEmpty() || name.equals(".")) continue;
            Entry folder = entry(current);
            if (folder == null || folder.kind() != Kind.DIRECTORY) return null;
            if (name.equals("..")) {
                current = folder.parent().isEmpty() ? ROOT : folder.parent();
            } else {
                var child = children(current).stream().filter(item -> item.name().equalsIgnoreCase(name)).findFirst();
                if (child.isEmpty()) return null;
                current = child.get().id();
            }
        }
        return entry(current);
    }

    public long systemDiskUsedBytes() {
        if (disk != null && disk.usedBytes() >= 0) return disk.usedBytes();
        long bytes = 0;
        for (Entry item : entries.values()) {
            if (!system(item.id()) && item.kind() != Kind.SHORTCUT && !inRecycle(item.id())) {
                bytes += item.content().getBytes(StandardCharsets.UTF_8).length;
            }
        }
        return bytes;
    }

    public boolean writableFolder(String id) {
        var entry = entries.get(id);
        return entry != null && !id.startsWith(VFS) && !id.startsWith(USB_VFS)
                && entry.kind() == Kind.DIRECTORY && !ROOT.equals(id) && !FLOPPY_DRIVE.equals(id) && !USB_DRIVE.equals(id)
                && !REMOVED_SHORTCUTS.equals(id) && !PLACED_SHORTCUTS.equals(id) && !inRecycle(id);
    }

    public boolean recycleHasItems() {
        for (var entry : entries.values()) {
            if (entry.kind() != Kind.SHORTCUT && !RECYCLE.equals(entry.id()) && inRecycle(entry.id())) return true;
        }
        return false;
    }

    public boolean inRecycle(String id) {
        for (var entry = entries.get(id); entry != null; entry = entries.get(entry.parent())) {
            if (RECYCLE.equals(entry.id())) return true;
        }
        return false;
    }

    public Entry create(String parent, Kind kind, String name, String content) throws IOException {
        requireFolder(parent);
        if (!CREATABLE_KINDS.contains(kind)) throw new IllegalArgumentException("无法创建此类型的文件。");
        var next = new LinkedHashMap<>(entries);
        String id = UUID.randomUUID().toString();
        var entry = new Entry(id, parent, unique(next, parent, normalize(name, kind)), kind, content, "");
        next.put(id, entry);
        commit(next);
        return entry;
    }

    public Entry createDefault(String parent, Kind kind) throws IOException {
        String name = switch (kind) {
            case DIRECTORY -> "新建文件夹";
            case TEXT -> "新建文本文档";
            case IMAGE -> "新建图画";
            case RAIL, SHORTCUT -> throw new IllegalArgumentException("无法创建此类型的文件。");
        };
        return create(parent, kind, name, "");
    }

    public void save(String id, String content) throws IOException {
        var entry = requireEditable(id);
        replace(new Entry(id, entry.parent(), entry.name(), entry.kind(), content, ""));
    }

    public void rename(String id, String name) throws IOException {
        var entry = requireEditable(id);
        String normalized = normalize(name, entry.kind());
        if (children(entry.parent()).stream().anyMatch(item -> !item.id().equals(id) && item.name().equalsIgnoreCase(normalized))) {
            throw new IllegalArgumentException("文件名已存在。");
        }
        replace(new Entry(id, entry.parent(), normalized, entry.kind(), entry.content(), ""));
    }

    public void copy(List<String> ids, boolean move) {
        ids.forEach(this::requireEditable);
        clipboard = List.copyOf(ids);
        cut = move;
    }

    public boolean canPaste(String folder) {
        return !clipboard.isEmpty() && writableFolder(folder)
                && clipboard.stream().allMatch(id -> entries.containsKey(id) && !inRecycle(id));
    }

    public List<Entry> paste(String folder) throws IOException {
        if (!canPaste(folder)) throw new IllegalArgumentException("剪贴板中没有可粘贴的文件。");
        for (var entry = entries.get(folder); entry != null; entry = entries.get(entry.parent())) {
            if (clipboard.contains(entry.id())) throw new IllegalArgumentException("不能将文件夹放进自身或其子文件夹。");
        }
        var next = new LinkedHashMap<>(entries);
        var pasted = new ArrayList<Entry>();
        for (String id : clipboard) {
            var source = requireEditable(id);
            if (cut && folder.equals(source.parent())) {
                pasted.add(source);
                continue;
            }
            String name = unique(next, folder, source.name());
            if (cut) {
                var result = new Entry(source.id(), folder, name, source.kind(), source.content(), "");
                next.put(result.id(), result);
                pasted.add(result);
            } else {
                pasted.add(copyTree(source, folder, name, next));
            }
        }
        if (!next.equals(entries)) commit(next);
        if (cut) clipboard = List.of();
        return List.copyOf(pasted);
    }

    public Entry transfer(String id, String folder, String name, boolean move) throws IOException {
        var source = requireEditable(id);
        requireFolder(folder);
        for (var parent = entry(folder); parent != null; parent = entry(parent.parent())) {
            if (id.equals(parent.id())) throw new IllegalArgumentException("不能将文件夹放进自身或其子文件夹。");
        }
        String normalized = normalize(name, source.kind());
        for (var sibling : children(folder)) {
            if (sibling.name().equalsIgnoreCase(normalized) && !(move && sibling.id().equals(id))) {
                throw new IllegalArgumentException("目标已存在。");
            }
        }
        var next = new LinkedHashMap<>(entries);
        Entry result;
        if (move) {
            result = new Entry(id, folder, normalized, source.kind(), source.content(), "");
            next.put(id, result);
        } else {
            result = copyTree(source, folder, normalized, next);
        }
        if (!next.equals(entries)) commit(next);
        return result;
    }

    public Entry createExact(String parent, Kind kind, String name, String content) throws IOException {
        String normalized = normalize(name, kind);
        if (children(parent).stream().anyMatch(item -> item.name().equalsIgnoreCase(normalized))) {
            throw new IllegalArgumentException("目标已存在。");
        }
        return create(parent, kind, normalized, content);
    }

    private Entry copyTree(Entry source, String folder, String name, Map<String, Entry> next) {
        var result = new Entry(UUID.randomUUID().toString(), folder, name, source.kind(), source.content(), "");
        next.put(result.id(), result);
        for (var child : children(source.id())) copyTree(child, result.id(), child.name(), next);
        return result;
    }

    public boolean shortcutRemoved(String programId) {
        var entry = entries.get(shortcutId(programId));
        return entry != null && !PLACED_SHORTCUTS.equals(entry.parent());
    }

    public boolean shortcutPlaced(String programId) {
        var entry = entries.get(shortcutId(programId));
        return entry != null && PLACED_SHORTCUTS.equals(entry.parent());
    }

    public ShortcutPosition preferredShortcutPosition(String programId) {
        var entry = entries.get(shortcutId(programId));
        if (entry == null || !PLACED_SHORTCUTS.equals(entry.parent()) || entry.content().isEmpty()) return null;
        String placement = entry.content();
        try {
            int separator = placement.indexOf(',');
            if (separator >= 0) {
                return new ShortcutPosition(Integer.parseInt(placement.substring(0, separator)),
                        Integer.parseInt(placement.substring(separator + 1)));
            }
            int slot = Integer.parseInt(placement);
            if (slot < 0 || slot >= 72) return null;
            // Slots above 55 can only come from the earlier eight-row desktop.
            int rows = slot < 56 ? 7 : 8;
            return new ShortcutPosition(slot / rows, slot % rows);
        } catch (NumberFormatException e) {
            return null;
        }
    }

    public void placeShortcut(String programId, String name, ShortcutPosition position) throws IOException {
        String placement = position.column() + "," + position.row();
        replace(new Entry(shortcutId(programId), PLACED_SHORTCUTS, name, Kind.SHORTCUT, placement, ""));
    }

    private static String shortcutId(String programId) {
        return "shortcut:" + programId;
    }

    public void recycle(List<String> ids) throws IOException {
        recycle(ids, Map.of());
    }

    public void recycle(List<String> ids, Map<String, String> shortcuts) throws IOException {
        if (ids.isEmpty() && shortcuts.isEmpty()) return;
        var next = new LinkedHashMap<>(entries);
        for (String id : ids) {
            var entry = requireEditable(id);
            next.put(id, new Entry(id, RECYCLE, entry.name(), entry.kind(), entry.content(), entry.parent()));
        }
        for (var shortcut : shortcuts.entrySet()) {
            String id = shortcutId(shortcut.getKey());
            var entry = entries.get(id);
            if (entry != null && !PLACED_SHORTCUTS.equals(entry.parent())) continue;
            String previousFolder = entry == null ? DESKTOP : PLACED_SHORTCUTS;
            next.put(id, new Entry(id, RECYCLE, shortcut.getValue(), Kind.SHORTCUT, "", previousFolder));
        }
        commit(next);
    }

    public void restore(List<String> ids) throws IOException {
        if (ids.isEmpty()) return;
        var next = new LinkedHashMap<>(entries);
        for (String id : ids) {
            var entry = entries.get(id);
            if (entry == null || !RECYCLE.equals(entry.parent())) throw new IllegalArgumentException("请选择回收站中的文件。");
            if (entry.kind() == Kind.SHORTCUT) {
                if (PLACED_SHORTCUTS.equals(entry.originalParent())) {
                    next.put(id, new Entry(id, PLACED_SHORTCUTS, entry.name(), Kind.SHORTCUT, "", ""));
                } else next.remove(id);
            } else {
                String parent = writableFolder(entry.originalParent()) ? entry.originalParent() : DOCUMENTS;
                next.put(id, new Entry(id, parent, unique(next, parent, entry.name()), entry.kind(), entry.content(), ""));
            }
        }
        commit(next);
    }

    public void emptyRecycle() throws IOException {
        var next = new LinkedHashMap<>(entries);
        next.values().removeIf(entry -> entry.kind() != Kind.SHORTCUT && !RECYCLE.equals(entry.id()) && inRecycle(entry.id()));
        next.replaceAll((id, entry) -> entry.kind() == Kind.SHORTCUT && RECYCLE.equals(entry.parent())
                ? new Entry(id, REMOVED_SHORTCUTS, entry.name(), entry.kind(), "", "") : entry);
        commit(next);
    }

    private void replace(Entry entry) throws IOException {
        var next = new LinkedHashMap<>(entries);
        next.put(entry.id(), entry);
        commit(next);
    }

    private Entry requireEditable(String id) {
        var entry = entries.get(id);
        if (entry == null || system(id) || entry.kind() == Kind.SHORTCUT || inRecycle(id)) {
            throw new IllegalArgumentException("此文件无法修改。");
        }
        return entry;
    }

    private void requireFolder(String folder) {
        if (!writableFolder(folder)) throw new IllegalArgumentException("此位置不能存放文件。");
    }

    private static String normalize(String name, Kind kind) {
        String value = name.strip();
        boolean hasExtension = value.toLowerCase(Locale.ROOT).endsWith(kind.extension);
        String stem = hasExtension ? value.substring(0, value.length() - kind.extension.length()).strip() : value;
        if (stem.isEmpty() || stem.equals(".") || stem.equals("..") || stem.length() > 70
                || value.chars().anyMatch(c -> Character.isISOControl(c) || "\\/:*?\"<>|".indexOf(c) >= 0)) {
            throw new IllegalArgumentException("请输入有效文件名。");
        }
        return hasExtension ? value : value + kind.extension;
    }

    private static String unique(Map<String, Entry> entries, String parent, String name) {
        var siblings = entries.values().stream().filter(entry -> entry.parent().equals(parent))
                .map(entry -> entry.name().toLowerCase(Locale.ROOT)).collect(java.util.stream.Collectors.toSet());
        if (!siblings.contains(name.toLowerCase(Locale.ROOT))) return name;
        int dot = name.lastIndexOf('.');
        String base = dot > 0 ? name.substring(0, dot) : name;
        String extension = dot > 0 ? name.substring(dot) : "";
        for (int n = 2; ; n++) {
            String candidate = base + " (" + n + ")" + extension;
            if (!siblings.contains(candidate.toLowerCase(Locale.ROOT))) return candidate;
        }
    }
}
