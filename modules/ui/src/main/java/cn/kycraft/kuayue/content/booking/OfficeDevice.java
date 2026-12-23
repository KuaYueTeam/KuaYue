package cn.kycraft.kuayue.content.booking;

import cn.kycraft.kuayue.storage.*;
import cn.kycraft.kuayue.storage.Workstation.Software;
import net.minecraft.core.*;
import net.minecraft.core.component.DataComponents;
import net.minecraft.nbt.*;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.*;
import net.minecraft.world.item.*;
import net.minecraft.world.item.component.CustomData;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;

import java.io.IOException;
import java.util.*;
import java.util.function.Supplier;

/** Persistent hardware. The four printer slots are original, stock, output A and output B. */
final class OfficeDevice extends BlockEntity implements Workstation.Terminal, Workstation.Reader {
    static final String SCANS = "测绘图纸/";
    static final String SHELL = "系统/desktop.json";
    final SimpleContainer slots;
    final EnumSet<Software> installed = EnumSet.noneOf(Software.class);
    UUID disk = UUID.randomUUID();
    String selected = "";
    private BlockPos link;
    private long revision;

    OfficeDevice(BlockPos pos, BlockState state) {
        super(ComputerHardware.DEVICE.get(), pos, state);
        slots = new SimpleContainer(computer() ? 0 : reader() ? 1 : 4);
        slots.addListener(c -> { revision++; setChanged(); });
    }

    boolean computer() { return getBlockState().is(TicketOfficeComputer.BLOCK.get()); }
    boolean reader() { return getBlockState().is(ComputerHardware.READER.get()); }
    boolean nearby(ServerPlayer p) {
        return connected() && p.isAlive() && p.level() == level && p.distanceToSqr(worldPosition.getCenter()) <= 36;
    }

    @Override public boolean connected() {
        return level != null && !isRemoved() && level.hasChunkAt(worldPosition)
                && level.getBlockEntity(worldPosition) == this;
    }
    @Override public ItemStack card() { return slots.getItem(0); }
    @Override public long revision() { return revision; }

    private List<OfficeDevice> adjacent(boolean computers) {
        var devices = new ArrayList<OfficeDevice>();
        for (var direction : Direction.Plane.HORIZONTAL) {
            var pos = worldPosition.relative(direction);
            if (level.hasChunkAt(pos) && level.getBlockEntity(pos) instanceof OfficeDevice device
                    && device.computer() == computers) devices.add(device);
        }
        return devices;
    }

    OfficeDevice host() {
        var nearby = adjacent(true);
        if (link != null) return nearby.stream().filter(pc -> link.equals(pc.worldPosition)).findFirst().orElse(null);
        return nearby.size() == 1 ? nearby.getFirst() : null;
    }

    String switchHost() {
        var choices = adjacent(true);
        if (choices.isEmpty()) return "请将设备放在电脑旁";
        int current = choices.indexOf(host());
        link = choices.get((current + 1) % choices.size()).worldPosition;
        revision++;
        setChanged();
        return "连接电脑 " + link.toShortString();
    }

    OfficeDevice peripheral(boolean reader) {
        var choices = adjacent(false).stream().filter(d -> d.reader() == reader && d.host() == this).toList();
        return choices.size() == 1 ? choices.getFirst() : null;
    }

    PathWorkVolume volume() { return ComputerDisks.open(level.getServer(), disk); }

    void scan(String name) throws IOException {
        var printer = printer();
        WorkFiles.validName(name);
        if (name.length() > 64) throw new IllegalArgumentException("原稿名称过长");
        byte[] bytes = Workstation.Programs.drawings().scan(printer.slots.getItem(0));
        String path = SCANS + name + ".nbt";
        if (volume().paths().contains(path)) throw new IllegalArgumentException("已有同名扫描件，请更换名称");
        volume().write(path, bytes);
        selected = path;
        setChanged();
    }

    private static void validateScan(String path) {
        if (!path.startsWith(SCANS)) throw new IllegalArgumentException("请选择扫描件");
        WorkFiles.validName(path.substring(SCANS.length()));
    }

    void select(String path) throws IOException {
        validateScan(path);
        if (!volume().paths().contains(path)) throw new IllegalArgumentException("扫描件已移除");
        selected = path;
        setChanged();
    }

    private byte[] scanBytes(String path) throws IOException {
        if (path.isEmpty()) throw new IllegalArgumentException("请先在电脑上扫描或选中测绘图纸");
        validateScan(path);
        return volume().read(path);
    }

    private OfficeDevice printer() {
        var printer = peripheral(false);
        if (printer == null) throw new IllegalArgumentException("请连接一台图纸扫描打印机");
        return printer;
    }

    void printScan() throws IOException {
        var printer = printer();
        var tray = printer.slots;
        if (!tray.getItem(2).isEmpty()) throw new IllegalArgumentException("请先取走成品 A");
        var result = Workstation.Programs.drawings().print(scanBytes(selected), tray.getItem(1));
        tray.removeItem(1, 1);
        tray.setItem(2, result);
    }

    @Override public Workstation connect(Software app) {
        if (!computer() || !installed.contains(app)) return null;
        var pc = this;

        var files = volume().excludingRoots("系统", "测绘图纸");
        return new Workstation() {
            public boolean connected() {
                return pc.connected() && installed.contains(app);
            }

            public boolean valid(ServerPlayer player) {
                return pc.nearby(player) && installed.contains(app);
            }

            public WorkVolume volume() {
                return files;
            }

            private String source = selected;

            public byte[] scan() throws IOException {
                return scanBytes(source);
            }

            public List<String> scans() throws IOException {
                return pc.volume().paths().stream()
                        .filter(p -> p.startsWith(SCANS) && p.endsWith(".nbt"))
                        .sorted()
                        .toList();
            }

            public String selectedScan() {
                return source;
            }

            public void selectScan(String path) throws IOException {
                pc.select(path);
                source = path;
            }

            public Reader reader() {
                return peripheral(true);
            }

            public void printSheets(int count, Supplier<List<ItemStack>> job) {
                var tray = printer().slots;
                if (!tray.getItem(1).is(Items.PAPER) || tray.getItem(1).isEmpty())
                    throw new IllegalArgumentException("请在打印机内放入白纸");
                if (count < 1 || count > 2 || tray.getItem(1).getCount() < count)
                    throw new IllegalArgumentException("请在打印机内放入至少 " + count + " 张纸");
                if (!tray.getItem(2).isEmpty() || count == 2 && !tray.getItem(3).isEmpty())
                    throw new IllegalArgumentException("请先取走成品图纸");
                var outputs = job.get();
                if (outputs.size() != count || outputs.stream().anyMatch(ItemStack::isEmpty))
                    throw new IllegalStateException("图纸不完整");
                if (outputs.size() > 2) throw new IllegalStateException("单次最多输出两张图纸");
                if (tray.getItem(1).getCount() < outputs.size())
                    throw new IllegalArgumentException("请在打印机内放入至少 " + outputs.size() + " 张纸");
                tray.removeItem(1, outputs.size());
                tray.setItem(2, outputs.getFirst());
                if (outputs.size() > 1) tray.setItem(3, outputs.get(1));
            }
        };
    }

    private void writeDisk(CompoundTag tag) {
        tag.putUUID("Disk", disk);
        for (var program : installed) tag.putBoolean(program.key(), true);
        tag.putString("Selected", selected);
    }

    private void readDisk(CompoundTag tag) {
        if (tag.hasUUID("Disk")) disk = tag.getUUID("Disk");
        installed.clear();
        for (var program : Software.values()) if (tag.getBoolean(program.key())) installed.add(program);
        selected = tag.getString("Selected");
    }

    void pack(ItemStack stack) { CustomData.update(DataComponents.CUSTOM_DATA, stack, this::writeDisk); }
    void unpack(ItemStack stack) { readDisk(stack.getOrDefault(DataComponents.CUSTOM_DATA, CustomData.EMPTY).copyTag()); }

    @Override protected void saveAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.saveAdditional(tag, registries);
        if (computer()) writeDisk(tag);
        else {
            if (link != null) tag.putLong("Link", link.asLong());
            var items = NonNullList.withSize(slots.getContainerSize(), ItemStack.EMPTY);
            for (int i = 0; i < items.size(); i++) items.set(i, slots.getItem(i));
            ContainerHelper.saveAllItems(tag, items, registries);
        }
    }

    @Override protected void loadAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.loadAdditional(tag, registries);
        if (computer()) readDisk(tag);
        else {
            link = tag.contains("Link") ? BlockPos.of(tag.getLong("Link")) : null;
            var items = NonNullList.withSize(slots.getContainerSize(), ItemStack.EMPTY);
            ContainerHelper.loadAllItems(tag, items, registries);
            for (int i = 0; i < items.size(); i++) slots.setItem(i, items.get(i));
        }
    }
}
