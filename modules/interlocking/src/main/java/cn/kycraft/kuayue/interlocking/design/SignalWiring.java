package cn.kycraft.kuayue.interlocking.design;

import cn.kycraft.kuayue.interlocking.cbi.CbiEquipment.CbiInterlockingBlockEntity;
import cn.kycraft.kuayue.interlocking.design.RelayPlant.Kind;
import cn.kycraft.kuayue.interlocking.design.RelayPlant.Unit;
import cn.kycraft.kuayue.storage.DeviceLinkEndpoint;
import cn.kycraft.kuayue.storage.DeviceLinks;
import cn.kycraft.kuayue.storage.ServerRacks;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.chunk.status.ChunkStatus;

import java.util.*;

/**
 * One view of existing connections. The original plant and device records still drive operation.
 */
final class SignalWiring {
    private static final String ID = "SignalWireIdentity";
    private static final Map<BlockEntity, UUID> identities = new WeakHashMap<>();

    static boolean supported(Level level, BlockPos pos) {
        return level.hasChunkAt(pos)
                && (level.getBlockEntity(pos) instanceof DeviceLinkEndpoint
                        || level.getBlockState(pos).getBlock() instanceof RelayEquipment.Cabinet);
    }

    record End(BlockPos pos, BlockEntity tile, RelayPlant plant, Unit unit) {
        UUID id() {
            if (unit != null) return unit.id();
            var data = tile.getPersistentData();
            return data.hasUUID(ID) ? data.getUUID(ID) : identities.computeIfAbsent(tile, t -> UUID.randomUUID());
        }

        // Browsing alone never dirties a chunk. Persist the identity before the player walks away.
        UUID remember() {
            UUID id = id();
            if (unit == null && !tile.getPersistentData().hasUUID(ID)) {
                tile.getPersistentData().putUUID(ID, id);
                tile.setChanged();
            }
            return id;
        }

        boolean frame() {
            return unit == null ? tile instanceof RelayTile : unit.kind() == Kind.FRAME;
        }

        String label() {
            if (unit != null) return plant.name + " · " + unit.label();
            if (tile instanceof InterfaceCabinet6502.Tile cabinet) return cabinet.wireLabel();
            if (tile instanceof CbiInterlockingBlockEntity cbi) return cbi.linkLabel();
            if (tile instanceof DeviceLinkEndpoint device)
                return device.linkRole() == DeviceLinkEndpoint.Role.GSM_R_TERMINAL
                                || device.linkRole() == DeviceLinkEndpoint.Role.SERVER_RACK
                        ? device.linkLabel() : device.linkRole().title;
            return "分线盘";
        }

        WirePoint point(boolean manual) {
            var last =
                    unit != null
                            ? unit.at(unit.width() - 1, unit.height() - 1)
                            : tile instanceof DeviceLinkEndpoint device
                                    ? device.wireUpper(pos).immutable()
                                    : pos;
            var name = label();
            return new WirePoint(
                    id(), pos, last, name.substring(0, Math.min(120, name.length())), true, manual);
        }

        List<BlockPos> cells() {
            if (unit == null) return List.of(pos);
            var cells = new ArrayList<BlockPos>();
            for (int x = 0; x < unit.width(); x++)
                for (int y = 0; y < unit.height(); y++) cells.add(unit.at(x, y));
            return cells;
        }
    }

    /**
     * Only for committed tool actions. Check the saved chunk status before requesting FULL.
     * ServerChunkCache uses a short-lived UNKNOWN ticket for a synchronous read. No force
     * loading, player ticket or persistent tick subscription is installed by this tool.
     */
    static End loadForEdit(ServerLevel level, BlockPos pos) {
        if (!level.isInWorldBounds(pos) || !level.getWorldBorder().isWithinBounds(pos)) return null;
        if (!level.hasChunkAt(pos)) {
            var saved = level.getChunk(pos.getX() >> 4, pos.getZ() >> 4, ChunkStatus.EMPTY, true);
            if (!saved.getPersistedStatus().isOrAfter(ChunkStatus.FULL)) return null;
            level.getChunkAt(pos);
        }
        return at(level, pos);
    }

    static End at(ServerLevel level, BlockPos hit) {
        if (!level.hasChunkAt(hit)) return null;
        var tile = level.getBlockEntity(hit);
        if (tile instanceof DeviceLinkEndpoint device) {
            var origin = device.wireOrigin(hit).immutable();
            var source = level.getBlockEntity(origin);
            return source instanceof DeviceLinkEndpoint ? new End(origin, source, null, null) : null;
        }
        if (!(tile instanceof RelayTile)
                || !(tile.getBlockState().getBlock() instanceof RelayEquipment.Cabinet block))
            return null;
        var plant = RelayWorld.get(level).at(hit);
        if (plant == null)
            return block.kind == Kind.FRAME ? new End(hit.immutable(), tile, null, null) : null;
        var unit = plant.tiles.get(hit);
        return new End(unit.origin(), tile, plant, unit);
    }

    private final ServerLevel level;
    private final End source;
    private final Map<BlockPos, WirePoint> peers = new LinkedHashMap<>();

    SignalWiring(ServerLevel level, End source) {
        this.level = level;
        this.source = source;
    }

    private UUID peerId(BlockPos pos) {
        var ids = source.tile.getPersistentData().getCompound("SignalWirePeers");
        var key = Long.toString(pos.asLong());
        return ids.hasUUID(key) ? ids.getUUID(key) : new UUID(0, pos.asLong());
    }

    private String peerLabel(BlockPos pos, String fallback) {
        var names = source.tile.getPersistentData().getCompound("SignalWireLabels");
        String label = names.getString(Long.toString(pos.asLong()));
        return label.isEmpty() ? fallback : label;
    }

    private void add(BlockPos pos, boolean manual, String fallback) {
        End end = at(level, pos);
        if (end != null) {
            var point = end.point(manual);
            if (manual) peers.put(point.pos(), point);
            else peers.putIfAbsent(point.pos(), point);
        } else if (manual && !level.hasChunkAt(pos)) {
            BlockPos imm = pos.immutable();
            peers.putIfAbsent(imm, new WirePoint(peerId(imm), imm, imm, fallback, false, true));
        }
    }

    private void addBroken(BlockPos pos, String fallback) {
        BlockPos imm = pos.immutable();
        String base = peerLabel(imm, fallback);
        String name = base.endsWith("（已失效）") ? base : base + "（已失效）";
        peers.putIfAbsent(
                imm,
                new WirePoint(
                        peerId(imm),
                        imm,
                        imm,
                        name.substring(0, Math.min(120, name.length())),
                        true,
                        true));
    }

    private void addUnit(Unit unit) {
        if (unit == null) return;
        var last = unit.at(unit.width() - 1, unit.height() - 1);
        if (!level.hasChunkAt(unit.origin())) {
            peers.put(
                    unit.origin(),
                    new WirePoint(unit.id(), unit.origin(), last, unit.label(), false, true));
        } else add(unit.origin(), true, unit.label());
    }

    List<WirePoint> connections() {
        peers.clear();
        var pos = source.pos;
        if (source.tile instanceof DeviceLinkEndpoint device) {
            for (var other : DeviceLinks.connectedPositions(level, pos, device))
                add(other, device.linkedPositions().contains(other), "设备");
            for (var other : device.linkedPositions()) {
                if (other == null || other.equals(pos)) continue;
                BlockPos imm = other.immutable();
                if (!level.hasChunkAt(imm)) {
                    add(imm, true, peerLabel(imm, "设备"));
                } else if (!peers.containsKey(imm)) {
                    addBroken(imm, "设备");
                }
            }
        }
        if (source.tile instanceof InterfaceCabinet6502.Tile cabinet) addUnit(cabinet.rack());
        if (source.tile instanceof CbiInterlockingBlockEntity cbi) {
            for (var other : cbi.activeFrames())
                add(other, cbi.wiredFrames().contains(other), "分线盘");
            for (var other : cbi.wiredFrames()) {
                if (other == null) continue;
                BlockPos imm = other.immutable();
                if (!level.hasChunkAt(imm)) {
                    add(imm, true, "分线盘");
                } else if (peers.values().stream().noneMatch(p -> p.manual() && p.contains(imm))) {
                    addBroken(imm, "分线盘");
                }
            }
        }
        if (source.unit != null) {
            var id = source.unit.id();
            for (var link : source.plant.links) {
                if (id.equals(link.a())) addUnit(source.plant.units.get(link.b()));
                else if (id.equals(link.b())) addUnit(source.plant.units.get(link.a()));
            }
        }
        if (source.frame() || source.unit != null && source.unit.kind() == Kind.RACK) {
            var index = RelayWorld.get(level).wires;
            for (var cell : source.cells()) {
                for (var host : index.hostsAt(cell)) {
                    if (!level.hasChunkAt(host)) {
                        add(host, true, source.frame() ? "CBI 联锁机" : "6502 接口柜");
                    } else if (source.frame()
                            && level.getBlockEntity(host) instanceof CbiInterlockingBlockEntity cbi
                            && cbi.wiredFrames().contains(cell)) {
                        add(host, true, "CBI 联锁机");
                    } else if (source.unit != null
                            && level.getBlockEntity(host)
                                    instanceof InterfaceCabinet6502.Tile cabinet
                            && source.unit.equals(cabinet.rack())) {
                        add(host, true, "6502 接口柜");
                    }
                }
                if (source.frame())
                    for (var dir : Direction.Plane.HORIZONTAL) {
                        var host = cell.relative(dir);
                        if (level.hasChunkAt(host)
                                && level.getBlockEntity(host) instanceof CbiInterlockingBlockEntity)
                            add(host, false, "CBI 联锁机");
                    }
            }
        }
        return peers.values().stream()
                .sorted(
                        Comparator.comparing(WirePoint::manual)
                                .reversed()
                                .thenComparing(WirePoint::pos))
                .toList();
    }

    private static void cacheLabel(End self, End peer, boolean cut) {
        var data = self.tile.getPersistentData();
        var names = data.getCompound("SignalWireLabels");
        String key = Long.toString(peer.pos.asLong());
        var ids = data.getCompound("SignalWirePeers");
        if (cut) {
            names.remove(key);
            ids.remove(key);
        } else {
            names.putString(key, peer.point(true).name());
            ids.putUUID(key, peer.remember());
        }
        data.put("SignalWirePeers", ids);
        data.put("SignalWireLabels", names);
        self.tile.setChanged();
    }

    private static void clearCachedPeer(End self, BlockPos peerPos) {
        var data = self.tile.getPersistentData();
        String key = Long.toString(peerPos.asLong());
        var names = data.getCompound("SignalWireLabels");
        var ids = data.getCompound("SignalWirePeers");
        names.remove(key);
        ids.remove(key);
        data.put("SignalWirePeers", ids);
        data.put("SignalWireLabels", names);
        self.tile.setChanged();
    }

    String cutDangling(WirePoint peer) {
        BlockPos peerPos = peer.pos().immutable();
        if (source.tile instanceof DeviceLinkEndpoint first
                && first.linkedPositions().contains(peerPos)) {
            first.unlink(peerPos);
            if (level.hasChunkAt(peerPos)
                    && level.getBlockEntity(peerPos) instanceof DeviceLinkEndpoint other
                    && other.linkedPositions().contains(source.pos)) {
                other.unlink(source.pos);
            }
            var rack = ServerRacks.get(level).at(peerPos);
            if (rack != null) rack.wire(source.pos, false);
            clearCachedPeer(source, peerPos);
            String message = "已剪断 " + source.label() + " ↔ " + peer.name();
            if (connections().stream().anyMatch(p -> p.pos().equals(peerPos) && !p.manual()))
                message += "，相邻自动连接仍生效";
            return message;
        }
        if (source.tile instanceof CbiInterlockingBlockEntity cbi
                && cbi.wiredFrames().contains(peerPos)) {
            cbi.forgetFrame(peerPos);
            clearCachedPeer(source, peerPos);
            return "已剪断 " + source.label() + " ↔ " + peer.name();
        }
        if (source.frame() || (source.unit != null && source.unit.kind() == Kind.RACK)) {
            var index = RelayWorld.get(level).wires;
            boolean referenced = false;
            for (var cell : source.cells()) {
                if (index.hostsAt(cell).contains(peerPos)) {
                    referenced = true;
                    break;
                }
            }
            if (referenced
                    && level.hasChunkAt(peerPos)
                    && !(level.getBlockEntity(peerPos) instanceof CbiInterlockingBlockEntity)
                    && !(level.getBlockEntity(peerPos) instanceof InterfaceCabinet6502.Tile)) {
                WireIndex.update(level, peerPos, Set.of());
                return "已剪断 " + source.label() + " ↔ " + peer.name();
            }
        }
        return null;
    }

    String change(End target, boolean cut) {
        var a = source;
        var b = target;
        if (a.id().equals(b.id())) return "已取消选中，不能连接设备自身";
        if (a.tile instanceof DeviceLinkEndpoint first
                && b.tile instanceof DeviceLinkEndpoint second) {
            if (cut) {
                if (!first.linkedPositions().contains(b.pos)) return "连接已变化，请重新选择";
                first.unlink(b.pos);
                cacheLabel(a, b, true);
                if (second.linkedPositions().contains(a.pos)) {
                    second.unlink(a.pos);
                    cacheLabel(b, a, true);
                }
            } else {
                var result = DeviceLinks.connect(level, a.pos, first, b.pos, second);
                if (result.outcome() != DeviceLinks.Outcome.LINKED) return result.message();
                cacheLabel(a, b, false);
                cacheLabel(b, a, false);
            }
        } else if (a.unit != null && b.unit != null) {
            if (a.plant != b.plant) return "请连接同一份图纸的设备";
            if (!a.plant.link(a.unit, b.unit, cut)) return cut ? "连接已变化" : "已有信号线连接";
            RelayWorld.get(level).setDirty();
        } else {
            var host = a.tile instanceof DeviceLinkEndpoint ? a : b;
            var relay = host == a ? b : a;
            if (host.tile instanceof InterfaceCabinet6502.Tile cabinet
                    && relay.unit != null
                    && relay.unit.kind() == Kind.RACK) {
                if (cut) {
                    if (!relay.unit.equals(cabinet.rack())) return "连接已变化，请重新选择";
                    cabinet.unbindRack();
                } else {
                    if (relay.unit.equals(cabinet.rack())) return "已有信号线连接";
                    if (cabinet.rack() != null) return "请先用电工钳剪断接口柜原有的信号线";
                    cabinet.bindToRack(relay.plant, relay.unit);
                }
            } else if (host.tile instanceof CbiInterlockingBlockEntity cbi && relay.frame()) {
                var wired = relay.cells().stream().filter(cbi.wiredFrames()::contains).toList();
                if (cut) {
                    if (wired.isEmpty()) return "连接已变化，请重新选择";
                    wired.forEach(cbi::linkFrame);
                } else {
                    if (!wired.isEmpty()) return "已有信号线连接";
                    if (!cbi.linkFrame(relay.pos)) return "分线盘未加载";
                }
            } else return "这两台设备没有兼容的信号线接口";
        }
        String message = (cut ? "已剪断 " : "已连接 ") + a.label() + " ↔ " + b.label();
        if (cut
                && connections().stream()
                        .anyMatch(peer -> peer.id().equals(b.id()) && !peer.manual()))
            message += "，相邻自动连接仍生效";
        return message;
    }
}
