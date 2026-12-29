package cn.kycraft.kuayue.driving.data;

import cn.kycraft.kuayue.storage.WorkVolume;

import static cn.kycraft.kuayue.driving.data.LkjData.*;

import java.io.IOException;
import java.util.*;

public final class LkjProjectService {
    public record Compilation(boolean published, List<Issue> issues) {
        public Compilation {
            issues = List.copyOf(issues);
        }
    }

    private final WorkVolume volume;

    public LkjProjectService(WorkVolume volume) {
        this.volume = Objects.requireNonNull(volume);
    }

    public Project open(String projectPath) throws IOException {
        return LkjDataCodec.decodeProject(volume.read(projectPath));
    }

    public void save(String projectPath, Project snapshot) throws IOException {
        checkPaths(projectPath, snapshot.outputDirectory());
        volume.write(projectPath, LkjDataCodec.encodeProject(snapshot));
    }

    static void checkPaths(String project, String output) throws IOException {
        var source = cn.kycraft.lattice.core.vfs.VfsPath.of(project).requirePortable();
        var directory = cn.kycraft.lattice.core.vfs.VfsPath.of(output).requirePortable();
        for (var name : LkjDataCodec.OUTPUT_FILES)
            if (source.equals(directory.resolve(name)))
                throw new IOException("工程文件与编译输出重名，请另存工程或更换输出目录：" + name);
    }

    public Compilation compile(String projectPath, Project snapshot) throws IOException {
        // Immutable record graph fixes the exact saved snapshot before checking or generating
        // output.
        save(projectPath, snapshot);
        var scoped = LkjCompileScope.prepare(snapshot);
        var issues = LkjValidator.check(scoped);
        if (issues.stream().anyMatch(i -> i.severity() == Severity.ERROR))
            return new Compilation(false, issues);
        var files = LkjDataCodec.compile(scoped);
        volume.publish(snapshot.outputDirectory(), files);
        return new Compilation(true, issues);
    }
}
