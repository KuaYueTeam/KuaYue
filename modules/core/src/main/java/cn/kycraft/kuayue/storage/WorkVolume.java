package cn.kycraft.kuayue.storage;

import java.io.IOException;
import java.util.*;

/** Disk identity and relative paths are independent of the player accessing the disk. */
public interface WorkVolume extends AutoCloseable {
    UUID id();

    byte[] read(String path) throws IOException;

    /** Return null only for a missing path. I/O and permission failures remain errors. */
    default byte[] readIfPresent(String path) throws IOException {
        return paths().contains(path) ? read(path) : null;
    }

    void write(String path, byte[] bytes) throws IOException;

    /** Relative file paths visible to this application on this disk. */
    List<String> paths() throws IOException;

    /** Relative file names and available directories (trailing slash). */
    default List<String> entries() throws IOException { return paths(); }

    List<WorkFiles.Entry> list(String directory) throws IOException;

    default List<WorkFiles.Meta> listMeta(String directory) throws IOException {
        return list(directory).stream()
                .map(e -> new WorkFiles.Meta(e.name(), e.size(), e.modified()))
                .toList();
    }

    void delete(String path) throws IOException;

    /** Publish a fully generated compiler output set, preserving the old set on failure. */
    void publish(String directory, WorkFiles files) throws IOException;

    @Override
    default void close() throws IOException {}
}
