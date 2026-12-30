package cn.kycraft.kuayue.storage;

import cn.kycraft.lattice.core.vfs.VfsPath;

import java.io.IOException;
import java.util.*;

/** Application file selection. The drive is resolved again on the server, never by a client path. */
public record VolumeFile(boolean usb, UUID disk, String path) {
    public static final int MAX_TOKEN = 1024;

    public VolumeFile {
        Objects.requireNonNull(disk);
        if (path == null || path.length() > MAX_TOKEN - 38 || path.startsWith("/")
                || path.contains("\\") || path.contains(":"))
            throw new IllegalArgumentException("工作盘路径无效");
        String directory = path.endsWith("/") ? path.substring(0, path.length() - 1) : path;
        if (!directory.isEmpty()) validate(directory);
    }

    /** Only portable, relative paths with no implicit normalization are accepted. */
    public static void validate(String path) {
        if (path == null || path.length() > MAX_TOKEN - 38 || path.isBlank() || path.startsWith("/") || path.contains(":")
                || path.contains("\\") || !VfsPath.of(path).requirePortable().toString().equals(path))
            throw new IllegalArgumentException("请选用工作盘内的文件");
        for (var part : path.split("/", -1)) WorkFiles.validName(part);
    }

    public static boolean screen(String path) {
        try {
            validate(path);
            return path.endsWith(".cbi_screen") && !leaf(path).equals(".cbi_screen");
        } catch (IllegalArgumentException e) {
            return false;
        }
    }

    public String token() { return (usb ? "U" : "H") + disk + ":" + path; }
    public static boolean selected(String value) {
        return value != null && value.length() >= 38 && value.charAt(37) == ':'
                && (value.startsWith("U") || value.startsWith("H"));
    }

    public static VolumeFile parse(String token) {
        if (!selected(token)) throw new IllegalArgumentException("请重新选择磁盘和文件");
        return new VolumeFile(token.charAt(0) == 'U', UUID.fromString(token.substring(1,37)), token.substring(38));
    }

    public boolean folder() { return path.isEmpty() || path.endsWith("/"); }
    public String label() { return (usb ? "U 盘 /" : "本机盘 /") + path; }
    public static String leaf(String path) { return path.substring(path.lastIndexOf('/') + 1); }
    public VolumeFile parent() {
        if (path.isEmpty()) return this;
        int slash = path.lastIndexOf('/', path.length() - (folder() ? 2 : 1));
        return new VolumeFile(usb, disk, path.substring(0, slash+1));
    }
    public VolumeFile child(String name, String extension) {
        if (!folder()) throw new IllegalArgumentException("请先选择文件夹");
        WorkFiles.validName(name);
        if (!name.equals(name.strip()) || name.length() > 120 || name.equals(extension))
            throw new IllegalArgumentException("文件名无效或过长");
        return new VolumeFile(usb, disk, path + name + (name.endsWith(extension) ? "" : extension));
    }
    public WorkVolume require(WorkVolume current, String suffix) {
        if (current == null || !current.id().equals(disk)) throw new IllegalArgumentException("磁盘已更换，请重新选择");
        if (folder() || !path.endsWith(suffix) || leaf(path).equals(suffix))
            throw new IllegalArgumentException("文件类型不符");
        return current;
    }

    /** List names and empty folders, never read file bodies for the picker. */
    public static List<String> index(WorkVolume drive, boolean usb, String suffix) throws IOException {
        var result = new LinkedHashSet<String>();
        result.add(new VolumeFile(usb,drive.id(),"").token());
        for (String path : drive.entries()) {
            VolumeFile file;
            try {
                file = new VolumeFile(usb, drive.id(), path);
            } catch (IllegalArgumentException unsupported) {
                continue;
            }
            if (file.folder() || path.endsWith(suffix)) result.add(file.token());
            for (var dir=file.parent(); !dir.path.isEmpty(); dir=dir.parent()) result.add(dir.token());
        }
        return List.copyOf(result);
    }
}
