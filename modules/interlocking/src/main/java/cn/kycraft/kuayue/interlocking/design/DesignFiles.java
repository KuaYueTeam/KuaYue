package cn.kycraft.kuayue.interlocking.design;

import cn.kycraft.kuayue.storage.RailwayNbt;
import cn.kycraft.kuayue.interlocking.survey.*;
import cn.kycraft.kuayue.storage.WorkVolume;

import net.minecraft.nbt.*;

import java.io.*;
import java.util.*;

public final class DesignFiles {
    private static final int VERSION = 3;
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

    /** Field drawing. Excludes editor-only sheets and suspended circuits. */
    public static CompoundTag encode(InterlockingProject project) {
        return encode(project, false);
    }

    static CompoundTag encodeProject(InterlockingProject project) {
        return encode(project, true);
    }

    private static CompoundTag encode(InterlockingProject project, boolean editor) {
        var root = new CompoundTag();
        RailwayNbt.stamp(root, VERSION);
        var sheets = new ListTag();
        for (var paper : project.sheets) sheets.add(SurveyDocumentCodec.encode(paper));
        root.put("Survey", sheets);
        var source = project.edits;
        if (!source.parked.isEmpty()) {
            if (editor) {
                var inactive = new ListTag();
                for (var paper : project.available)
                    if (source.parked.containsKey(paper.id().toString()))
                        inactive.add(SurveyDocumentCodec.encode(paper));
                root.put("Parked", inactive);
            } else {
                source = source.copy();
                source.parked.clear();
                source.templates.keySet().retainAll(DesignScope.referencedTemplates(source, source.templates));
                source.cbiScreens.values().removeIf(screen ->
                        !project.plan.managedAreas.containsAll(screen.managedAreas()));
            }
        }
        root.put("Edits", AuthoringCodec.editTag(source));
        return root;
    }

    /** Decode a field drawing. Its declared terminal connections must match the equipment. */
    public static InterlockingProject decode(CompoundTag root) {
        var project = workspace(root);
        if (project.edits.externalBindings.values().stream()
                .anyMatch(x -> x.channel().local() != null)) TerminalPorts.validate(project, TerminalPorts.Stage.DRAFT);
        return project;
    }

    // Work in progress, including a resurvey preview, may still contain the original wiring.
    // Structural and scope checks apply here too. Wiring checks run when checking or compiling.
    static InterlockingProject workspace(CompoundTag root) {
        if (!RailwayNbt.isVersion(root, VERSION))
            throw new IllegalArgumentException(
                    "联锁工程版本 " + root.get("SchemaVersion") + " 不受支持，请从完整测绘图重新生成并出图");
        var papers =
                root.getList("Survey", Tag.TAG_COMPOUND).stream()
                        .map(t -> SurveyDocumentCodec.decode((CompoundTag) t))
                        .toList();
        var edits = AuthoringCodec.edits(root.getCompound("Edits"));
        if (papers.stream().anyMatch(SurveyDocument::hasDeclarations)
                || edits.draft == null
                        && !papers.stream()
                                .map(SurveyDocument::id)
                                .toList()
                                .equals(edits.station.managedAreas))
            throw new IllegalArgumentException("图纸含未受管资料或对站声明");
        var available = new ArrayList<>(papers);
        for (var entry : root.getList("Parked", Tag.TAG_COMPOUND)) {
            var sheet = SurveyDocumentCodec.decode((CompoundTag) entry);
            if (sheet.hasDeclarations() || !edits.parked.containsKey(sheet.id().toString())
                    || edits.station.managedAreas.contains(sheet.id()))
                throw new IllegalArgumentException("移出管辖的图幅与工程不一致");
            available.add(sheet);
        }
        return new InterlockingProject(available, edits);
    }

    public void save(String name, InterlockingProject project) throws IOException {
        savePath(path(name), project);
    }

    void savePath(String target, InterlockingProject project) throws IOException {
        var out = new ByteArrayOutputStream();
        NbtIo.writeCompressed(encodeProject(project), out);
        volume.write(target, out.toByteArray());
    }

    /** Restore an editable project, including unfinished wiring. */
    public InterlockingProject open(String name) throws IOException {
        return openPath(path(name));
    }

    InterlockingProject openPath(String path) throws IOException {
        var bytes = volume.read(path);
        return workspace(
                NbtIo.readCompressed(
                        new ByteArrayInputStream(bytes), NbtAccounter.create(256L << 20)));
    }
}
