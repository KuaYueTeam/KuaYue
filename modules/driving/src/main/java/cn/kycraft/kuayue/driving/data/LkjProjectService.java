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
        volume.write(projectPath, LkjDataCodec.encodeProject(snapshot));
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
