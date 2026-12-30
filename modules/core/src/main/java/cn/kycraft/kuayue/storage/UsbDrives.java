package cn.kycraft.kuayue.storage;

import net.minecraft.core.component.DataComponents;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.component.CustomData;

import java.io.IOException;
import java.util.Objects;
import java.util.UUID;

/** Portable USB drive contract backed by a standard {@link PathWorkVolume}. */
public final class UsbDrives {
    public static final String DISK_KEY = "UsbDisk";

    /** Implemented by portable USB drive items. */
    public interface Carrier {}

    private UsbDrives() {}

    public static boolean isUsb(ItemStack stack) {
        return stack != null && !stack.isEmpty() && stack.getItem() instanceof Carrier;
    }

    /** Read the existing disk UUID without mutating the item stack. Returns {@code null} if uninitialized. */
    public static UUID existingIdentity(ItemStack stack) {
        if (!isUsb(stack)) return null;
        return readIdentity(stack.getOrDefault(DataComponents.CUSTOM_DATA, CustomData.EMPTY).copyTag());
    }

    /** Return the disk UUID, generating and persisting a new UUID on first use. */
    public static UUID identity(ItemStack stack) {
        if (!isUsb(stack)) throw new IllegalArgumentException("物品不是 U 盘");
        UUID existing = existingIdentity(stack);
        if (existing != null) return existing;
        UUID created = UUID.randomUUID();
        CustomData.update(DataComponents.CUSTOM_DATA, stack, tag -> tag.putUUID(DISK_KEY, created));
        return created;
    }

    /** Borrows the server-cached volume. ComputerDisks closes it when the server stops. */
    public static PathWorkVolume open(MinecraftServer server, ItemStack stack) {
        Objects.requireNonNull(server, "server");
        return ComputerDisks.open(server, identity(stack));
    }

    public static PathWorkVolume openExisting(MinecraftServer server, ItemStack stack) {
        Objects.requireNonNull(server, "server");
        UUID id = existingIdentity(stack);
        return id == null ? null : ComputerDisks.open(server, id);
    }

    public static UUID readIdentity(CompoundTag tag) {
        return tag != null && tag.hasUUID(DISK_KEY) ? tag.getUUID(DISK_KEY) : null;
    }

    public static UUID ensureIdentity(CompoundTag tag) {
        Objects.requireNonNull(tag, "tag");
        UUID existing = readIdentity(tag);
        if (existing != null) return existing;
        UUID created = UUID.randomUUID();
        tag.putUUID(DISK_KEY, created);
        return created;
    }

    public static String shortId(UUID id) {
        return id == null ? "" : id.toString().substring(0, 8);
    }

    /** Reject actions queued before a removable disk was swapped or ejected. */
    public static void requireCurrent(UUID expected, UUID current) {
        if (expected == null || !expected.equals(current))
            throw new IllegalArgumentException("U 盘已更换或移除，请重新选择");
    }

    /** Copy a regular VFS file to the same relative path, without replacing an existing file. */
    public static void copyFile(WorkVolume source, WorkVolume target, String path) throws IOException {
        copyFile(source, target, path, false);
    }

    /** The server may replace an existing file only after the player confirms the destination. */
    public static void copyFile(WorkVolume source, WorkVolume target, String path, boolean replace)
            throws IOException {
        if (!replace && target.paths().contains(path)) throw new IOException("目标文件已存在，请确认替换");
        copyFile(source, path, target, path);
    }

    /** Copy a regular VFS file between two volumes. Path safety is enforced by each volume. */
    public static void copyFile(WorkVolume source, String sourcePath, WorkVolume target, String targetPath)
            throws IOException {
        Objects.requireNonNull(source, "source");
        Objects.requireNonNull(target, "target");
        byte[] bytes = source.read(sourcePath);
        target.write(targetPath, bytes);
    }
}
