package cn.kycraft.kuayue.interlocking.design;

import cn.kycraft.kuayue.interlocking.design.InterlockingHostEndpoint.PortIssue;
import cn.kycraft.kuayue.interlocking.design.StandardPorts.PortBindingDescriptor;
import cn.kycraft.kuayue.interlocking.design.StandardPorts.StandardPortId;
import cn.kycraft.kuayue.interlocking.design.StationTelemetry.BlockSnapshot;
import cn.kycraft.kuayue.interlocking.design.StationTelemetry.PointPosition;
import cn.kycraft.kuayue.interlocking.design.StationTelemetry.PointSnapshot;
import cn.kycraft.kuayue.interlocking.design.StationTelemetry.SectionSnapshot;
import cn.kycraft.kuayue.interlocking.design.StationTelemetry.SignalSnapshot;
import cn.kycraft.kuayue.interlocking.design.StationTelemetry.StationTelemetrySnapshot;
import cn.kycraft.kuayue.interlocking.design.StationTelemetry.ZoneSnapshot;
import cn.kycraft.kuayue.dispatch.StationMonitor;

import com.lowdragmc.lowdraglib2.gui.holder.ModularUIContainerMenu;

import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.StringTag;
import net.minecraft.nbt.Tag;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.neoforge.network.PacketDistributor;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;

import java.util.*;

/** Network payloads and compact NBT codecs for the workstation CBI operator software. */
public final class CbiOperatorPackets {
    public static final ResourceLocation COMMAND_ID =
            ResourceLocation.parse("kuayue:cbi_operator_cmd");

    private CbiOperatorPackets() {}

    public enum Op {
        REFRESH,
        SELECT_HOST,
        LOAD_SCREEN,
        GENERATE_TEMP_SCREEN,
        PRESS,
        LATCH,
        COMBO,
        SEAL_CONFIRM,
        SEAL_CANCEL,
        REPORT_TRAIN;

        StationMonitor.Query query() {
            return switch (this) {
                case REPORT_TRAIN -> StationMonitor.Query.REPORT_TRAIN;
                case REFRESH -> StationMonitor.Query.REFRESH;
                case SELECT_HOST -> StationMonitor.Query.SELECT_HOST;
                case LOAD_SCREEN -> StationMonitor.Query.LOAD_SCREEN;
                case GENERATE_TEMP_SCREEN -> StationMonitor.Query.GENERATE_TEMP_SCREEN;
                default -> null;
            };
        }
    }

    public record Command(int menu, Op op, long revision, String arg1, String arg2, boolean flag)
            implements CustomPacketPayload {
        public static final Type<Command> TYPE = new Type<>(COMMAND_ID);

        @Override
        public Type<Command> type() {
            return TYPE;
        }
    }

    public static void register(RegisterPayloadHandlersEvent e) {
        e.registrar("1")
                .playToServer(
                        Command.TYPE,
                        StreamCodec.of(
                                (b, r) -> {
                                    b.writeVarInt(r.menu);
                                    b.writeEnum(r.op);
                                    b.writeLong(r.revision);
                                    b.writeUtf(r.arg1 == null ? "" : r.arg1, 1024);
                                    b.writeUtf(r.arg2 == null ? "" : r.arg2, 1024);
                                    b.writeBoolean(r.flag);
                                },
                                b ->
                                        new Command(
                                                b.readVarInt(),
                                                b.readEnum(Op.class),
                                                b.readLong(),
                                                b.readUtf(1024),
                                                b.readUtf(1024),
                                                b.readBoolean())),
                        (r, c) ->
                                c.enqueueWork(
                                        () -> {
                                            if (c.player() instanceof ServerPlayer p
                                                    && p.containerMenu
                                                            instanceof ModularUIContainerMenu menu
                                                    && menu.containerId == r.menu
                                                    && menu.stillValid(p)) {
                                                if (menu.uiHolder instanceof CbiOperatorMenu h) {
                                                    h.handle(p, r);
                                                } else if (r.op.query() != null
                                                        && menu.uiHolder
                                                                instanceof StationMonitor.Holder h
                                                        && h.stationMonitor() != null) {
                                                    h.stationMonitor()
                                                            .query(
                                                                    p,
                                                                    r.menu,
                                                                    r.op.query(),
                                                                    r.arg1,
                                                                    r.revision);
                                                }
                                            }
                                        }));
    }

    static void send(int menuId, Op op, long revision, String arg1, String arg2, boolean flag) {
        PacketDistributor.sendToServer(
                new Command(
                        menuId,
                        op,
                        revision,
                        arg1 == null ? "" : arg1,
                        arg2 == null ? "" : arg2,
                        flag));
    }

    static CompoundTag writeTelemetry(StationTelemetrySnapshot snap) {
        var tag = new CompoundTag();
        tag.putBoolean("Online", snap.online());
        var disc = new ListTag();
        for (String a : snap.disconnectedAreas()) disc.add(StringTag.valueOf(a));
        tag.put("DisconnectedAreas", disc);

        var sigs = new ListTag();
        for (var s : snap.signals()) {
            var st = new CompoundTag();
            st.putString("Area", s.area());
            st.putString("Id", s.signalId());
            st.putString("Name", s.name());
            st.put("Lamps", stringList(s.litLamps()));
            st.put("Aspects", stringList(s.aspects()));
            st.putString("Valid", s.valid().name());
            st.putString("Open", s.open().name());
            st.putBoolean("Online", s.online());
            sigs.add(st);
        }
        tag.put("Signals", sigs);

        var secs = new ListTag();
        for (var s : snap.sections()) {
            var st = new CompoundTag();
            st.putString("Area", s.area());
            st.putString("Id", s.sectionId());
            st.putString("Name", s.name());
            st.putString("Occupied", s.occupied().name());
            st.putString("Valid", s.valid().name());
            st.putString("Locked", s.locked().name());
            st.putString("Unlocking", s.unlocking().name());
            st.putBoolean("Online", s.online());
            secs.add(st);
        }
        tag.put("Sections", secs);

        var pts = new ListTag();
        for (var p : snap.points()) {
            var pt = new CompoundTag();
            pt.putString("Area", p.area());
            pt.putString("Id", p.forkId());
            pt.putString("Name", p.name());
            pt.put("Group", stringList(p.groupForks()));
            pt.putString("Position", p.position().name());
            pt.putString("Valid", p.valid().name());
            pt.putString("SingleLocked", p.singleLocked().name());
            pt.putString("SectionLocked", p.sectionLocked().name());
            pt.putBoolean("Online", p.online());
            pt.putBoolean("Inverted", p.inverted());
            pts.add(pt);
        }
        tag.put("Points", pts);

        var blks = new ListTag();
        for (var b : snap.blocks()) {
            var bt = new CompoundTag();
            bt.putString("Area", b.area());
            bt.putString("Id", b.gateId());
            bt.putString("Name", b.name());
            var lamps = new CompoundTag();
            b.lamps().forEach((k, v) -> lamps.putString(k, v.name()));
            bt.put("Lamps", lamps);
            bt.putString("Bell", b.bell().name());
            bt.putString("AxleHealthy", b.axleHealthy().name());
            bt.putString("AxleClear", b.axleClear().name());
            bt.putString("AxleOccupied", b.axleOccupied().name());
            bt.putBoolean("Online", b.online());
            blks.add(bt);
        }
        tag.put("Blocks", blks);

        var zones = new ListTag();
        for (var z : snap.zones()) {
            var zt = new CompoundTag();
            zt.putString("Area", z.area());
            zt.putString("Zone", z.zoneId());
            zt.put("Forks", stringList(z.forkIds()));
            zt.putString("Name", z.name());
            zt.putString("Yzsj", z.yzsj().name());
            zt.putString("Alarm", z.alarm().name());
            zt.putString("T3m", z.timer3m().name());
            zt.putString("T30s", z.timer30s().name());
            zt.putBoolean("Online", z.online());
            zones.add(zt);
        }
        tag.put("Zones", zones);
        return tag;
    }

    static StationTelemetrySnapshot readTelemetry(CompoundTag tag) {
        if (tag == null || tag.isEmpty()) {
            return new StationTelemetrySnapshot(
                    List.of(), List.of(), List.of(), List.of(), List.of(), false, Set.of());
        }
        boolean online = tag.getBoolean("Online");
        var disc = readStringSet(tag.getList("DisconnectedAreas", Tag.TAG_STRING));

        var sigs = new ArrayList<SignalSnapshot>();
        for (var el : tag.getList("Signals", Tag.TAG_COMPOUND)) {
            var st = (CompoundTag) el;
            sigs.add(
                    new SignalSnapshot(
                            st.getString("Area"),
                            st.getString("Id"),
                            st.getString("Name"),
                            readStringSet(st.getList("Lamps", Tag.TAG_STRING)),
                            readStringSet(st.getList("Aspects", Tag.TAG_STRING)),
                            readValue(st.getString("Valid")),
                            readValue(st.getString("Open")),
                            st.getBoolean("Online")));
        }

        var secs = new ArrayList<SectionSnapshot>();
        for (var el : tag.getList("Sections", Tag.TAG_COMPOUND)) {
            var st = (CompoundTag) el;
            secs.add(
                    new SectionSnapshot(
                            st.getString("Area"),
                            st.getString("Id"),
                            st.getString("Name"),
                            readValue(st.getString("Occupied")),
                            readValue(st.getString("Valid")),
                            readValue(st.getString("Locked")),
                            readValue(st.getString("Unlocking")),
                            st.getBoolean("Online")));
        }

        var pts = new ArrayList<PointSnapshot>();
        for (var el : tag.getList("Points", Tag.TAG_COMPOUND)) {
            var pt = (CompoundTag) el;
            pts.add(
                    new PointSnapshot(
                            pt.getString("Area"),
                            pt.getString("Id"),
                            pt.getString("Name"),
                            readStringSet(pt.getList("Group", Tag.TAG_STRING)),
                            readPointPos(pt.getString("Position")),
                            readValue(pt.getString("Valid")),
                            readValue(pt.getString("SingleLocked")),
                            readValue(pt.getString("SectionLocked")),
                            pt.getBoolean("Online"), pt.getBoolean("Inverted")));
        }

        var blks = new ArrayList<BlockSnapshot>();
        for (var el : tag.getList("Blocks", Tag.TAG_COMPOUND)) {
            var bt = (CompoundTag) el;
            var lamps = new LinkedHashMap<String, LogicGraph.Value>();
            var lTag = bt.getCompound("Lamps");
            for (String k : lTag.getAllKeys()) lamps.put(k, readValue(lTag.getString(k)));
            blks.add(
                    new BlockSnapshot(
                            bt.getString("Area"),
                            bt.getString("Id"),
                            bt.getString("Name"),
                            lamps,
                            readValue(bt.getString("Bell")),
                            readValue(bt.getString("AxleHealthy")),
                            readValue(bt.getString("AxleClear")),
                            readValue(bt.getString("AxleOccupied")),
                            bt.getBoolean("Online")));
        }

        var zones = new ArrayList<ZoneSnapshot>();
        for (var el : tag.getList("Zones", Tag.TAG_COMPOUND)) {
            var zt = (CompoundTag) el;
            zones.add(
                    new ZoneSnapshot(
                            zt.getString("Area"),
                            readStringSet(zt.getList("Forks", Tag.TAG_STRING)),
                            zt.getString("Zone"), zt.getString("Name"),
                            readValue(zt.getString("Yzsj")),
                            readValue(zt.getString("Alarm")),
                            readValue(zt.getString("T3m")),
                            readValue(zt.getString("T30s")),
                            zt.getBoolean("Online")));
        }
        return new StationTelemetrySnapshot(sigs, secs, pts, blks, zones, online, disc);
    }

    static ListTag writePortBindings(List<PortBindingDescriptor> bindings) {
        var list = new ListTag();
        for (var b : bindings) {
            var bt = new CompoundTag();
            bt.putString("ElementKey", b.elementKey());
            bt.putString("Port", b.primaryPort().encode());
            bt.put("MemberForks", stringList(b.memberForks()));
            bt.putBoolean("Maintained", b.maintained());
            bt.putBoolean("Seal", b.requiresSealConfirm());
            bt.putIntArray("Racks", b.targetRacks());
            list.add(bt);
        }
        return list;
    }

    static List<PortBindingDescriptor> readPortBindings(ListTag list) {
        var out = new ArrayList<PortBindingDescriptor>(list.size());
        for (var el : list) {
            var bt = (CompoundTag) el;
            var racks = new ArrayList<Integer>();
            for (int r : bt.getIntArray("Racks")) racks.add(r);
            out.add(
                    new PortBindingDescriptor(
                            bt.getString("ElementKey"),
                            StandardPortId.decode(bt.getString("Port")),
                            readStringSet(bt.getList("MemberForks", Tag.TAG_STRING)),
                            bt.getBoolean("Maintained"),
                            bt.getBoolean("Seal"),
                            racks));
        }
        return out;
    }

    static ListTag writeIssues(List<PortIssue> issues) {
        var list = new ListTag();
        for (var issue : issues) {
            var it = new CompoundTag();
            it.putString("Port", issue.port().encode());
            it.putString("Status", issue.status().name());
            it.putString("Detail", issue.detail());
            list.add(it);
        }
        return list;
    }

    static List<String> readIssueMessages(ListTag list) {
        var out = new ArrayList<String>(list.size());
        for (var el : list) {
            var it = (CompoundTag) el;
            out.add(it.getString("Status") + ": " + it.getString("Detail"));
        }
        return out;
    }

    private static ListTag stringList(Collection<String> values) {
        var list = new ListTag();
        for (String v : values) list.add(StringTag.valueOf(v));
        return list;
    }

    private static Set<String> readStringSet(ListTag list) {
        var set = new LinkedHashSet<String>();
        for (var el : list) set.add(el.getAsString());
        return set;
    }

    private static LogicGraph.Value readValue(String name) {
        if (name == null || name.isEmpty()) return LogicGraph.Value.UNKNOWN;
        try {
            return LogicGraph.Value.valueOf(name);
        } catch (IllegalArgumentException ignored) {
            return LogicGraph.Value.UNKNOWN;
        }
    }

    private static PointPosition readPointPos(String name) {
        if (name == null || name.isEmpty()) return PointPosition.UNKNOWN;
        try {
            return PointPosition.valueOf(name);
        } catch (IllegalArgumentException ignored) {
            return PointPosition.UNKNOWN;
        }
    }
}
