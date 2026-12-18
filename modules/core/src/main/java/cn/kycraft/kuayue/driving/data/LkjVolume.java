package cn.kycraft.kuayue.driving.data;

import java.io.IOException;
import java.util.*;

/** Disk identity and relative paths are independent of the player accessing the disk. */
public interface LkjVolume {
    UUID id();

    byte[] read(String path) throws IOException;

    void write(String path, byte[] bytes) throws IOException;

    List<LkjFileArea.Entry> list(String directory) throws IOException;

    void delete(String path) throws IOException;

    /** Publish a fully generated compiler output set, preserving the old set on failure. */
    void publish(String directory, LkjFileArea files) throws IOException;
}
