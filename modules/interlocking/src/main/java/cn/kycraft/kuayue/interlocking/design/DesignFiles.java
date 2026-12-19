package cn.kycraft.kuayue.interlocking.design;

import cn.kycraft.kuayue.interlocking.survey.*;
import cn.kycraft.kuayue.storage.WorkVolume;

import net.minecraft.nbt.*;

import java.io.*;
import java.util.*;

public final class DesignFiles {
    private static final String DIR = "联锁设计";
    private final WorkVolume volume;

    public DesignFiles(WorkVolume volume) {
        this.volume = volume;
    }

    static String path(String name) {
        if (name.isBlank()
                || name.length() > 55
                || !name.matches("[\\p{L}\\p{N}_（）() ·-]+")
                || !name.equals(name.strip()))
            throw new IllegalArgumentException("工程名仅使用文字、数字、空格、括号和连接符");
        return DIR + "/" + name + ".nbt";
    }

    public List<String> list() throws IOException {
        return volume.listMeta(DIR).stream()
                .map(e -> e.name())
                .filter(s -> s.endsWith(".nbt"))
                .map(s -> s.substring(0, s.length() - 4))
                .toList();
    }

    public static byte[] edits(InterlockingProject.Edits e) {
        return AuthoringCodec.edits(e);
    }

    public static InterlockingProject.Edits decodeEdits(byte[] data) {
        return AuthoringCodec.edits(data);
    }

    public static CompoundTag encode(InterlockingProject project) {
        var root = new CompoundTag();
        root.putInt("Version", 1);
        var sheets = new ListTag();
        for (var paper : project.sheets) sheets.add(SurveyDocumentCodec.encode(paper));
        root.put("Survey", sheets);
        root.putByteArray("Edits", edits(project.edits));
        return root;
    }

    public static InterlockingProject decode(CompoundTag root) {
        if (root.getInt("Version") != 1)
            throw new IllegalArgumentException(
                    "Unsupported interlocking project version " + root.getInt("Version"));
        var papers =
                root.getList("Survey", Tag.TAG_COMPOUND).stream()
                        .map(t -> SurveyDocumentCodec.decode((CompoundTag) t))
                        .toList();
        return new InterlockingProject(papers, decodeEdits(root.getByteArray("Edits")));
    }

    public void save(String name, InterlockingProject project) throws IOException {
        var target = path(name);
        var out = new ByteArrayOutputStream();
        NbtIo.writeCompressed(encode(project), out);
        volume.write(target, out.toByteArray());
    }

    public InterlockingProject open(String name) throws IOException {
        var bytes = volume.read(path(name));
        return decode(
                NbtIo.readCompressed(
                        new ByteArrayInputStream(bytes), NbtAccounter.create(256L << 20)));
    }
}
