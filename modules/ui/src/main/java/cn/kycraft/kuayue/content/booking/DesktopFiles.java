package cn.kycraft.kuayue.content.booking;

import com.google.gson.Gson;
import net.minecraft.nbt.*;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.*;

/** Entry-level conditional writes for the desktop's virtual files on the physical machine. */
public final class DesktopFiles {
    private static final Gson JSON = new Gson();

    private DesktopFiles() {}

    private static byte[] bytes(Object value) {
        return JSON.toJson(value).getBytes(StandardCharsets.UTF_8);
    }

    /** Return changes for editable entries, with the identity of each entry the user actually edited. */
    public static ListTag changes(byte[] before, byte[] after) throws IOException {
        var old = KuaYueFiles.validateDesktop(before);
        var next = KuaYueFiles.validateDesktop(after);
        var ids = new LinkedHashSet<>(old.keySet());
        ids.addAll(next.keySet());
        var changes = new ListTag();
        for (String id : ids) {
            var previous = old.get(id);
            var entry = next.get(id);
            if (KuaYueFiles.system(id) || Objects.equals(previous, entry)) continue;
            var op = new CompoundTag();
            op.putString("Id", id);
            if (previous != null) op.putUUID("Expected", UUID.nameUUIDFromBytes(bytes(previous)));
            if (entry != null) op.putByteArray("Entry", bytes(entry));
            changes.add(op);
        }
        return changes;
    }

    static byte[] apply(byte[] current, ListTag changes) throws IOException {
        var entries = KuaYueFiles.validateDesktop(current);
        var seen = new HashSet<String>();
        for (var element : changes) {
            var op = (CompoundTag) element;
            String id = op.getString("Id");
            if (KuaYueFiles.system(id) || id.isBlank() || !seen.add(id)) throw new IOException("文件标识无效");
            var previous = entries.get(id);
            if (previous == null ? op.contains("Expected") : !op.hasUUID("Expected")
                    || !UUID.nameUUIDFromBytes(bytes(previous)).equals(op.getUUID("Expected")))
                throw new IOException("文件已更改，请重新核对");
            if (!op.contains("Entry")) {
                if (previous == null) throw new IOException("文件已移除");
                entries.remove(id);
                continue;
            }
            var next = JSON.fromJson(new String(op.getByteArray("Entry"), StandardCharsets.UTF_8), KuaYueFiles.Entry.class);
            if (next == null || !id.equals(next.id()) || previous != null && next.kind() != previous.kind())
                throw new IOException("文件记录无效");
            entries.put(id, next);
        }
        var names = new HashSet<List<String>>();
        for (var entry : entries.values()) {
            if (KuaYueFiles.system(entry.id()) || KuaYueFiles.RECYCLE.equals(entry.parent())
                    || entry.kind() == KuaYueFiles.Kind.SHORTCUT) continue;
            if (!names.add(Arrays.asList(entry.parent(), entry.name()))) throw new IOException("文件名冲突");
        }
        byte[] bytes = bytes(entries.values().stream().filter(e -> !KuaYueFiles.system(e.id())).toList());
        if (bytes.length > ComputerNetwork.MAX_DESKTOP) throw new IOException("桌面文件过大");
        KuaYueFiles.validateDesktop(bytes);
        return bytes;
    }
}
