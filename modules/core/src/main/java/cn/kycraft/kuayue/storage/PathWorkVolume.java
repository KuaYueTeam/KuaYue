package cn.kycraft.kuayue.storage;

import cn.kycraft.lattice.core.vfs.backend.DirectoryVfs;

import java.io.*;
import java.nio.file.Path;
import java.util.UUID;

/** Directory-backed work disk. All file operations use Lattice VFS. */
public final class PathWorkVolume extends VfsWorkVolume {
    public PathWorkVolume(UUID id, Path root) {
        super(id, open(id, root));
    }

    private static DirectoryVfs open(UUID id, Path root) {
        try {
            return new DirectoryVfs("kuayue:work/" + id, root);
        } catch (IOException failure) {
            throw new UncheckedIOException(failure);
        }
    }
}
