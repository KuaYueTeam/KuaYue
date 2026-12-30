package cn.kycraft.kuayue.content.booking;

import net.minecraft.resources.ResourceLocation;
import cn.kycraft.kuayue.storage.*;
import net.minecraft.core.*;
import net.minecraft.core.component.DataComponents;
import net.minecraft.nbt.*;
import net.minecraft.network.chat.Component;
import net.minecraft.network.protocol.game.ClientboundBlockEntityDataPacket;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.*;
import net.minecraft.world.item.*;
import net.minecraft.world.item.component.CustomData;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;

import java.io.IOException;
import java.util.*;
import java.util.function.Supplier;

/**
 * Persistent office hardware.
 * <ul>
 *   <li>Computer: 1 USB drive slot and a set of cable-linked endpoint positions ({@code "Links"}).</li>
 *   <li>IC card reader: 1 card slot and a cable-linked host computer ({@code "Host"}).</li>
 *   <li>Drawing printer: 4 slots (original, stock, output A, output B) and a cable-linked host computer ({@code "Host"}).</li>
 * </ul>
 */
final class OfficeDevice extends BlockEntity
        implements Workstation.Terminal, Workstation.Reader, DeviceLinkEndpoint {
    static final String SCANS = "测绘图纸/";
    static final String SHELL = "系统/desktop.json";
    private static final String LINKS_KEY = "Links";
    private static final String HOST_KEY = "Host";

    final ComputerDesk desk = new ComputerDesk();
    final SimpleContainer slots;
    private static final ResourceLocation STPC = SoftwareReg.builtin("stpc");
    private static final ResourceLocation DMIS = SoftwareReg.builtin("dmis");
    final Set<ResourceLocation> installed = new LinkedHashSet<>();
    private final Map<ResourceLocation, Workstation.Session> sessions = new HashMap<>();
    private final Map<ResourceLocation, UUID> selectedRacks = new HashMap<>();

    List<ServerRacks.Rack> connectedRacks() {
        if (!computer() || !connected() || !(level instanceof ServerLevel world))
            return List.of();
        return ServerRacks.get(world).connected(worldPosition, linkedEndpoints);
    }
    UUID disk = UUID.randomUUID();
    String selected = "";
    private final Set<BlockPos> linkedEndpoints = new LinkedHashSet<>();
    private BlockPos linkedHost;
    private long revision;

    OfficeDevice(BlockPos pos, BlockState state) {
        super(ComputerHardware.DEVICE.get(), pos, state);
        slots = new SimpleContainer(computer() ? 1 : reader() ? 1 : 4);
        slots.addListener(c -> { revision++; setChanged(); });
    }

    private boolean dismantled;
    private CompoundTag monitor = new CompoundTag();

    void updateMonitor() {
        if (!(level instanceof ServerLevel server) || !computer() || isRemoved()) return;
        var next = desk.display();
        for (var app : installed) next.putBoolean(SoftwareReg.key(app), true);
        if (monitor.equals(next)) return;
        monitor = next;
        super.setChanged();
        server.sendBlockUpdated(worldPosition, getBlockState(), getBlockState(), 2);
    }

    @Override public CompoundTag getUpdateTag(HolderLookup.Provider registries) {
        return monitor.copy();
    }

    @Override public ClientboundBlockEntityDataPacket getUpdatePacket() {
        return computer() ? ClientboundBlockEntityDataPacket.create(this) : null;
    }

    @Override public void handleUpdateTag(CompoundTag tag, HolderLookup.Provider registries) {
        monitor = tag;
    }

    @Override public void onDataPacket(net.minecraft.network.Connection connection,
            ClientboundBlockEntityDataPacket packet, HolderLookup.Provider registries) {
        handleUpdateTag(packet.getTag(), registries);
    }


    @Override public void onLoad() {
        super.onLoad();
        publishComputer();
        if (computer() && level != null && level.isClientSide) {
            cn.kycraft.kuayue.content.booking.client.TicketOfficeComputerPanel.track(this, () -> monitor);
        } else updateMonitor();
    }

    @Override public void setChanged() {
        super.setChanged();
        publishComputer();
        updateMonitor();
    }

    private void publishComputer() {
        if (!dismantled && !isRemoved() && level instanceof ServerLevel server && computer())
            StationLinks.get(server).put(worldPosition, new StationLinks.Node(disk, linkRole(),
                    linkedEndpoints, installed.contains(STPC) ? selectedRacks.get(STPC) : null,
                    installed.contains(DMIS), 0));
    }

    @Override public void offerInstall(ServerPlayer player, ResourceLocation id) {
        ComputerNetwork.show(player, this, "install", id.toString());
    }

    @Override public boolean computer() { return getBlockState().is(TicketOfficeComputer.BLOCK.get()); }
    boolean reader() { return getBlockState().is(ComputerHardware.READER.get()); }
    boolean nearby(ServerPlayer p) {
        return connected() && p.isAlive() && p.level() == level && p.distanceToSqr(worldPosition.getCenter()) <= 36;
    }

    @Override public boolean connected() {
        return level != null && !isRemoved() && level.hasChunkAt(worldPosition)
                && level.getBlockEntity(worldPosition) == this;
    }
    @Override public ItemStack card() { return reader() ? slots.getItem(0) : ItemStack.EMPTY; }
    @Override public long revision() { return revision; }

    @Override public Role linkRole() {
        return computer() ? Role.COMPUTER : reader() ? Role.CARD_READER : Role.PRINTER;
    }

    @Override public String linkLabel() {
        return linkRole().title + "（" + worldPosition.toShortString() + "）";
    }

    @Override public boolean canLinkTo(DeviceLinkEndpoint other) {
        if (other == null) return false;
        return computer() ? other.linkRole() != Role.COMPUTER : other.linkRole() == Role.COMPUTER;
    }

    @Override public boolean toggleLink(BlockPos otherPos, DeviceLinkEndpoint other) {
        BlockPos immutable = otherPos.immutable();
        if (computer()) {
            boolean added;
            if (linkedEndpoints.remove(immutable)) {
                added = false;
            } else {
                linkedEndpoints.add(immutable);
                added = true;
            }
            revision++;
            setChanged();
            return added;
        }
        if (immutable.equals(linkedHost)) {
            linkedHost = null;
            revision++;
            setChanged();
            return false;
        }
        // Detach previous host symmetrically before rebinding to the new host.
        if (linkedHost != null
                && level != null
                && !level.isClientSide
                && level.hasChunkAt(linkedHost)
                && level.getBlockEntity(linkedHost) instanceof DeviceLinkEndpoint previous) {
            previous.unlink(worldPosition);
        }
        linkedHost = immutable;
        revision++;
        setChanged();
        return true;
    }

    @Override public void unlink(BlockPos otherPos) {
        if (otherPos == null) return;
        if (computer()) {
            if (linkedEndpoints.remove(otherPos)) {
                revision++;
                setChanged();
            }
        } else if (otherPos.equals(linkedHost)) {
            linkedHost = null;
            revision++;
            setChanged();
        }
    }

    @Override public Collection<BlockPos> linkedPositions() {
        if (computer()) return List.copyOf(linkedEndpoints);
        return linkedHost == null ? List.of() : List.of(linkedHost);
    }

    void unlinkAll() {
        if (computer() && level instanceof ServerLevel server) {
            dismantled = true;
            StationLinks.get(server).remove(worldPosition);
        }
        var linked = linkedPositions();
        DeviceLinks.unlinkAll(level, worldPosition, linked);
        if (level instanceof ServerLevel world) {
            var racks = ServerRacks.get(world);
            for (var other : linked) {
                var rack = racks.at(other);
                if (rack != null) rack.wire(worldPosition, false);
            }
        }
        if (computer()) {
            linkedEndpoints.clear();
        } else {
            linkedHost = null;
        }
        revision++;
        setChanged();
    }

    OfficeDevice linkedHost() {
        if (computer() || level == null) return null;
        for (var pos : DeviceLinks.connectedPositions(level, worldPosition, this)) {
            if (level.hasChunkAt(pos)
                    && level.getBlockEntity(pos) instanceof OfficeDevice pc
                    && pc.computer()) {
                return pc;
            }
        }
        return null;
    }

    private List<OfficeDevice> linkedPeripherals(boolean wantReader) {
        if (!computer() || level == null) return List.of();
        var choices = new ArrayList<OfficeDevice>();
        for (var pos : DeviceLinks.connectedPositions(level, worldPosition, this)) {
            if (!level.hasChunkAt(pos)) continue;
            if (level.getBlockEntity(pos) instanceof OfficeDevice device
                    && !device.computer()
                    && device.reader() == wantReader) {
                choices.add(device);
            }
        }
        return choices;
    }

    OfficeDevice peripheral(boolean wantReader) {
        var choices = linkedPeripherals(wantReader);
        return choices.size() == 1 ? choices.getFirst() : null;
    }

    boolean hasUsb() {
        return computer() && UsbDrives.isUsb(slots.getItem(0));
    }

    UUID usbId() {
        return hasUsb() ? UsbDrives.existingIdentity(slots.getItem(0)) : null;
    }

    PathWorkVolume usbVolume() {
        return hasUsb() && level != null && level.getServer() != null
                ? UsbDrives.open(level.getServer(), slots.getItem(0))
                : null;
    }

    boolean insertUsb(ServerPlayer player, ItemStack stack) {
        if (!computer() || !UsbDrives.isUsb(stack)) return false;
        if (hasUsb()) {
            player.displayClientMessage(Component.literal("电脑已插有 U 盘，请先弹出"), true);
            return false;
        }
        UUID id = UsbDrives.identity(stack);
        slots.setItem(0, stack.split(1));
        player.displayClientMessage(Component.literal("已插入 U 盘（" + UsbDrives.shortId(id) + "）"), true);
        return true;
    }

    boolean ejectUsb(ServerPlayer player) {
        if (!hasUsb()) return false;
        ItemStack removed = slots.removeItem(0, 1);
        UUID id = UsbDrives.existingIdentity(removed);
        if (!player.addItem(removed)) player.drop(removed, false);
        player.displayClientMessage(
                Component.literal("已弹出 U 盘" + (id == null ? "" : "（" + UsbDrives.shortId(id) + "）")),
                true);
        return true;
    }

    private PathWorkVolume requireUsb() {
        var usb = usbVolume();
        if (usb == null) throw new IllegalArgumentException("请先插入 U 盘");
        return usb;
    }

    void copyFromUsb(String path, boolean replace) throws IOException {
        var usb = requireUsb();
        UsbDrives.copyFile(usb, volume().excludingRoots("系统"), path, replace);
        setChanged();
    }

    void copyToUsb(String path, boolean replace) throws IOException {
        var usb = requireUsb();
        UsbDrives.copyFile(volume().excludingRoots("系统"), usb, path, replace);
        setChanged();
    }

    void deleteFromUsb(String path) throws IOException {
        requireUsb().delete(path);
        setChanged();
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
        var choices = linkedPeripherals(false);
        if (choices.isEmpty()) throw new IllegalArgumentException("请用信号线连接一台图纸扫描打印机");
        if (choices.size() > 1) throw new IllegalArgumentException("已连接多台图纸扫描打印机，请断开多余连接");
        return choices.getFirst();
    }

    void printScan() throws IOException {
        var printer = printer();
        var tray = printer.slots;
        if (!tray.getItem(2).isEmpty()) throw new IllegalArgumentException("请先取走成品 A");
        var result = Workstation.Programs.drawings().print(scanBytes(selected), tray.getItem(1));
        tray.removeItem(1, 1);
        tray.setItem(2, result);
    }

    @Override public void open(ServerPlayer player, ResourceLocation software, Workstation host) {
        ComputerNetwork.show(player, this, "open", "");
        if (desk.foreground().isEmpty()) ComputerNetwork.launch(player, this, software.toString());
    }

    void closeProgram() {
        if (!desk.foreground().isEmpty() && !desk.foreground().equals("SCANNER")) {
            var app = SoftwareReg.parse(desk.foreground());
            if (!app.retainSession()) sessions.remove(app.id());
        }
        desk.foreground("");
        updateMonitor();
    }

    @Override public Workstation connect(ResourceLocation app) {
        if (!computer() || !installed.contains(app)) return null;
        var pc = this;

        var files = volume().excludingRoots("系统", "测绘图纸");
        return new Workstation() {
            public <T> T shared(Class<T> type, java.util.function.Supplier<T> create) {
                return sessions.computeIfAbsent(app, k -> new Workstation.Session()).get(type, create);
            }
            public void menuChanged(ServerPlayer player) {
                if (app.toString().equals(pc.desk.foreground()))
                    pc.desk.menu(player.getUUID(), player.containerMenu.containerId);
            }
            public UUID diskId() { return pc.disk; }
            public BlockPos position() { return pc.worldPosition; }
            public UUID selectedRack() { return pc.selectedRacks.get(app); }
            public List<ServerRacks.Rack> racks() {
                return pc.connectedRacks();
            }
            public void selectRack(UUID id) {
                if (racks().stream().noneMatch(r -> r.id().equals(id)))
                    throw new IllegalArgumentException("机柜连接已断开");
                if (id.equals(pc.selectedRacks.put(app, id))) return;
                pc.setChanged();
            }

            public void clearSelectedRack() {
                if (pc.selectedRacks.remove(app) != null) pc.setChanged();
            }

            public boolean connected() {
                return pc.connected() && installed.contains(app);
            }

            public boolean valid(ServerPlayer player) {
                return pc.nearby(player) && installed.contains(app);
            }

            public WorkVolume volume() {
                return files;
            }

            public byte[] scan() throws IOException {
                return scanBytes(pc.selected);
            }

            public List<String> scans() throws IOException {
                return pc.volume().paths().stream()
                        .filter(p -> p.startsWith(SCANS) && p.endsWith(".nbt"))
                        .sorted()
                        .toList();
            }

            public String selectedScan() {
                return pc.selected;
            }

            public void selectScan(String path) throws IOException {
                pc.select(path);
            }

            public Reader reader() {
                return peripheral(true);
            }

            public WorkVolume usb() {
                var usb = pc.usbVolume();
                return usb == null ? null : usb.excludingRoots();
            }

            public List<BlockPos> linkedEndpoints() {
                var links = new LinkedHashSet<>(DeviceLinks.connectedPositions(pc.level, pc.worldPosition, pc));
                if (pc.level instanceof ServerLevel server) links.addAll(StationLinks.get(server).peers(pc.worldPosition));
                return List.copyOf(links);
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
        var targets = new CompoundTag();
        selectedRacks.forEach((app, id) -> targets.putUUID(SoftwareReg.key(app), id));
        if (!targets.isEmpty()) tag.put("ApplicationRacks", targets);
        for (var program : installed) tag.putBoolean(SoftwareReg.key(program), true);
        tag.putString("Selected", selected);
    }

    private void readDisk(CompoundTag tag) {
        if (tag.hasUUID("Disk")) disk = tag.getUUID("Disk");
        selectedRacks.clear();
        var targets = tag.getCompound("ApplicationRacks");
        for (var entry : SoftwareReg.entries()) {
            var program = entry.id();
            if (targets.hasUUID(SoftwareReg.key(program))) selectedRacks.put(program, targets.getUUID(SoftwareReg.key(program)));
        }
        // Only STPC needs a persistent background connection from older disks.
        if (tag.hasUUID("ServerRack")) selectedRacks.putIfAbsent(STPC, tag.getUUID("ServerRack"));
        installed.clear();
        for (var entry : SoftwareReg.entries()) if (tag.getBoolean(SoftwareReg.key(entry.id()))) installed.add(entry.id());
        selected = tag.getString("Selected");
    }

    void pack(ItemStack stack) { CustomData.update(DataComponents.CUSTOM_DATA, stack, this::writeDisk); }
    void unpack(ItemStack stack) { readDisk(stack.getOrDefault(DataComponents.CUSTOM_DATA, CustomData.EMPTY).copyTag()); }

    @Override protected void saveAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.saveAdditional(tag, registries);
        if (computer()) {
            writeDisk(tag);
            tag.putBoolean("Powered", monitor.getBoolean("Powered"));
            tag.putBoolean("Off", monitor.getBoolean("Off"));
            tag.putLongArray(LINKS_KEY, linkedEndpoints.stream().mapToLong(BlockPos::asLong).toArray());
        } else {
            if (linkedHost != null) tag.putLong(HOST_KEY, linkedHost.asLong());
        }
        var items = NonNullList.withSize(slots.getContainerSize(), ItemStack.EMPTY);
        for (int i = 0; i < items.size(); i++) items.set(i, slots.getItem(i));
        ContainerHelper.saveAllItems(tag, items, registries);
    }

    @Override protected void loadAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.loadAdditional(tag, registries);
        if (computer()) {
            readDisk(tag);
            desk.restorePower(tag);
            linkedEndpoints.clear();
            for (long raw : tag.getLongArray(LINKS_KEY)) {
                linkedEndpoints.add(BlockPos.of(raw));
            }
        } else {
            linkedHost = tag.contains(HOST_KEY) ? BlockPos.of(tag.getLong(HOST_KEY)) : null;
        }
        var items = NonNullList.withSize(slots.getContainerSize(), ItemStack.EMPTY);
        ContainerHelper.loadAllItems(tag, items, registries);
        for (int i = 0; i < items.size(); i++) slots.setItem(i, items.get(i));
    }
}
