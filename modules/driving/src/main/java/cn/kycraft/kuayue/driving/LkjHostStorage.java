package cn.kycraft.kuayue.driving;

import cn.kycraft.kuayue.storage.RailwayNbt;
import cn.kycraft.kuayue.driving.LkjMonitorHost.Memory;
import cn.kycraft.kuayue.driving.card.DutyCard;
import cn.kycraft.kuayue.driving.data.*;
import cn.kycraft.kuayue.time.RailwayClock;
import cn.kycraft.lattice.create.content.train.security.TrainInputEvents;
import net.minecraft.nbt.*;
import java.util.*;

/** Disk representation of one host. A failed restore must not mutate the source file area. */
final class LkjHostStorage {
    private static final int VERSION = 1;

    private LkjHostStorage() {}

    /** The board retains its file area, settings, duty card, releases and physical selectors.
     * Only an installed host owns speed samples, position, protection outputs and active displays. */
    static CompoundTag disconnected(CompoundTag installed) {
        if (!current(installed)) return installed.copy();
        var item = installed.copy();
        for (String key : List.of("SpeedTick", "SpeedFault", "PositionReference", "Runtime", "EverArmed",
                "Shunting", "BrakeStage", "ReleaseSpeed", "AuthorizedDisplay", "Displays")) item.remove(key);
        return item;
    }

    static CompoundTag save(Memory memory, LkjMonitorHost.DutyPosition dutyPosition,
                            LkjData.LineDirection signalBand) {
        if (memory.unreadable != null) return memory.unreadable.copy();
        CompoundTag tag = new CompoundTag();
        RailwayNbt.stamp(tag, VERSION);
        var maintenance = new ListTag();
        memory.maintenance.forEach(field -> maintenance.add(StringTag.valueOf(field)));
        tag.put("Maintenance", maintenance);
        tag.putLong("SpeedTick", memory.lastSpeedTick);
        tag.putBoolean("SpeedFault", memory.speedFault);
        tag.putString("DutySwitch", dutyPosition.name());
        tag.putString("SignalBand", signalBand.name());
        tag.put("Settings", memory.state.save());
        if (memory.notices.card() != null) {
            tag.put("Duty", memory.notices.card().save());
            var released = new CompoundTag();
            memory.notices.released().forEach((i, order) -> released.putString("" + i, order));
            tag.put("Released", released);
        }
        tag.put("Files", LkjDataCodec.writeFileArea(memory.files));
        tag.putBoolean("EverArmed", memory.everArmed);
        if (memory.reference != null) {
            var reference = new CompoundTag();
            reference.putUUID("Cab", memory.reference.cabId());
            reference.putUUID("Frame", memory.reference.frame().id());
            reference.putUUID("ForwardCarriage", memory.reference.frame().forwardCarriageId());
            reference.putUUID("ReverseCarriage", memory.reference.frame().reverseCarriageId());
            reference.putInt("Sense", memory.reference.direction());
            tag.put("PositionReference", reference);
        }
        tag.putBoolean("Shunting", memory.shunting);
        tag.putString("BrakeStage", memory.brakes.stage().name());
        tag.putDouble("ReleaseSpeed", memory.brakes.releaseSpeed());
        if (memory.authorizedDisplayId != null)
            tag.putUUID("AuthorizedDisplay", memory.authorizedDisplayId);
        ListTag displays = new ListTag();
        for (UUID display : memory.displays) displays.add(StringTag.valueOf(display.toString()));
        tag.put("Displays", displays);
        var runtime = memory.runtime;
        if (runtime != null && runtime.initialRoute() != null) {
            CompoundTag r = new CompoundTag();
            r.putUUID("Batch", runtime.data().batchId());
            r.putUUID("Route", runtime.initialRoute());
            r.putUUID("Station", runtime.station());
            r.putDouble("Length", runtime.trainLength());
            r.putDouble("Position", runtime.position());
            r.putDouble("Distance", runtime.distanceTravelled());
            r.putLong("GpsReferenceTick", memory.gpsReferenceTick);
            memory.history.save(r);
            var orders = new ListTag();
            for (var held : memory.signalControl.held()) {
                var order = new CompoundTag();
                order.putString("Id", held.target().id());
                order.putDouble("At", held.target().routePositionMeters());
                order.putDouble("Speed", held.target().speedKph());
                order.putDouble("End", held.end());
                orders.add(order);
            }
            r.put("CabOrders", orders);
            r.putBoolean("Positioned", runtime.positioned());
            ListTag choices = new ListTag();
            runtime.choices()
                    .forEach(
                            (k, v) -> {
                                CompoundTag c = new CompoundTag();
                                c.putUUID("Connection", k);
                                c.putUUID("Choice", v);
                                choices.add(c);
                            });
            r.put("Choices", choices);
            ListTag reds = new ListTag();
            for (UUID red : runtime.redSignals()) reds.add(StringTag.valueOf(red.toString()));
            r.put("Reds", reds);
            tag.put("Runtime", r);
        }
        return tag;
    }

    private static boolean current(CompoundTag tag) {
        return RailwayNbt.isVersion(tag, VERSION);
    }

    /** A new line batch invalidates the previous positioning map even if the new file is absent. */
    static LkjData.LoadResult loadFiles(Memory memory) {
        var loaded = LkjDataCodec.load(memory.files);
        memory.filesValid = loaded.valid();
        memory.runtime = loaded.valid() ? new LkjRuntime(loaded.data()) : null;
        memory.gps = Optional.empty();
        memory.gpsReferenceTick = Long.MIN_VALUE;
        memory.gpsError = "";
        if (loaded.valid()) {
            try {
                memory.gps = LkjDataCodec.loadGps(memory.files, loaded.data());
            } catch (java.io.IOException | RuntimeException e) {
                String reason = e instanceof IllegalArgumentException ? e.getMessage() : "定位文件损坏";
                memory.gpsError = "线路已装载，" + LkjDataCodec.GPS_FILE + " 未启用：" + reason;
                com.mojang.logging.LogUtils.getLogger().warn("{}", memory.gpsError);
            }
        }
        return loaded;
    }

    static Memory read(CompoundTag tag) {
        try {
            if (!tag.isEmpty() && !current(tag))
                throw new IllegalArgumentException("Unknown LKJ host version");
            return readMemory(tag);
        } catch (RuntimeException invalid) {
            var m = new Memory(new LkjState());
            m.everArmed = tag.getBoolean("EverArmed");
            m.unreadable = tag.copy();
            return m;
        }
    }

    private static Memory readMemory(CompoundTag tag) {

        Memory m = new Memory(LkjState.read(tag.getCompound("Settings")));
        m.everArmed = tag.getBoolean("EverArmed");
        m.speedFault = tag.getBoolean("SpeedFault");
        if (tag.contains("Maintenance")) {
            m.maintenance = tag.getList("Maintenance", Tag.TAG_STRING).stream().map(Tag::getAsString).toList();
            if (m.maintenance.size() >= LkjPerformance.MIN_SOURCES && m.maintenance.size() < LkjPerformance.SIZE) {
                var fields = new java.util.ArrayList<>(m.maintenance);
                fields.addAll(LkjPerformance.defaults().subList(fields.size(), LkjPerformance.SIZE));
                m.maintenance = java.util.List.copyOf(fields);
            }
            m.manual = LkjPerformance.manual(m.maintenance);
        }
        if (tag.contains("SpeedTick", Tag.TAG_LONG)) m.lastSpeedTick = tag.getLong("SpeedTick");
        for (var stage : LkjBrakeControl.Stage.values())
            if (stage.name().equals(tag.getString("BrakeStage")))
                m.brakes.restore(stage, tag.getDouble("ReleaseSpeed"));
        if (tag.contains("PositionReference")) {
            var reference = tag.getCompound("PositionReference");
            try {
                m.reference = new TrainInputEvents.CabReference(reference.getUUID("Cab"),
                        new TrainInputEvents.MotionFrame(reference.getUUID("Frame"),
                                reference.getUUID("ForwardCarriage"), reference.getUUID("ReverseCarriage")),
                        reference.getInt("Sense"));
            } catch (IllegalArgumentException invalid) {
                m.reference = null;
            }
        }
        if (tag.contains("AuthorizedDisplay") && !tag.hasUUID("AuthorizedDisplay"))
            throw new IllegalArgumentException("Invalid operating display");
        m.authorizedDisplayId =
                tag.hasUUID("AuthorizedDisplay") ? tag.getUUID("AuthorizedDisplay") : null;
        m.shunting = m.authorizedDisplayId == null && tag.getBoolean("Shunting");
        for (Tag entry : tag.getList("Displays", Tag.TAG_STRING))
            try {
                m.displays.add(UUID.fromString(entry.getAsString()));
            } catch (IllegalArgumentException ignored) {
                // Display registrations are advisory. Authority has its own identity.
            }
        if (tag.contains("Files") && !tag.contains("Files", Tag.TAG_COMPOUND))
            throw new IllegalArgumentException("主机文件区格式无效");
        m.files = LkjDataCodec.readFileArea(tag.getCompound("Files"));
        if (tag.contains("Duty")) {
            var duty = DutyCard.read(tag.getCompound("Duty"));
            m.notices = new LkjNotices(duty);
            var released = tag.getCompound("Released");
            for (String k : released.getAllKeys())
                m.notices.release(
                        new LkjNotices.Release(
                                duty.id(),
                                List.of(Integer.parseInt(k)),
                                released.getString(k),
                                false));
        }
        var loaded = loadFiles(m);
        if (loaded.valid()) {
            CompoundTag r = tag.getCompound("Runtime");
            if (r.hasUUID("Batch") && r.getUUID("Batch").equals(loaded.data().batchId())) {
                try {
                    Map<UUID, UUID> choices = new LinkedHashMap<>();
                    for (Tag entry : r.getList("Choices", Tag.TAG_COMPOUND)) {
                        var c = (CompoundTag) entry;
                        choices.put(c.getUUID("Connection"), c.getUUID("Choice"));
                    }
                    Set<UUID> reds = new HashSet<>();
                    for (Tag entry : r.getList("Reds", Tag.TAG_STRING))
                        reds.add(UUID.fromString(entry.getAsString()));
                    if (!r.contains("Position", Tag.TAG_DOUBLE) || !r.contains("Distance", Tag.TAG_DOUBLE)
                            || m.state.settings.invalidField().isPresent())
                        throw new IllegalArgumentException("定位数据不完整");
                    double length = m.state.settings.trainLengthMeters();
                    if (!Double.isFinite(length)) throw new IllegalArgumentException("计长未配置");
                    m.runtime.restore(
                            r.getUUID("Route"),
                            r.getUUID("Station"),
                            length,
                            r.getDouble("Position"),
                            r.getDouble("Distance"),
                            r.getBoolean("Positioned"),
                            choices,
                            reds);
                    m.gpsReferenceTick = r.contains("GpsReferenceTick", Tag.TAG_LONG)
                            ? r.getLong("GpsReferenceTick") : m.lastSpeedTick;
                    // Every alignment/correction is on the selected path. Allow a genuine
                    // overrun, but never a position further outside than all measured travel.
                    double travel = m.runtime.distanceTravelled();
                    if (m.runtime.positioned() && (m.runtime.position() < -travel
                            || m.runtime.position() > m.runtime.pieces().getLast().end() + travel))
                        throw new IllegalArgumentException("保存位置超出实测走行范围");
                    var orders = new ArrayList<LkjSignalControl.Restriction>();
                    for (var entry : r.getList("CabOrders", Tag.TAG_COMPOUND)) {
                        var order = (CompoundTag) entry;
                        var target = new LkjCurve.Target(order.getString("Id"), order.getDouble("At"),
                                order.getDouble("Speed"), true);
                        orders.add(new LkjSignalControl.Restriction(target, order.getDouble("End")));
                    }
                    m.history.restore(r);
                    m.signalControl.restore(orders, m.runtime.position());
                } catch (RuntimeException invalid) {
                    m.runtime = new LkjRuntime(loaded.data());
                    m.signalControl.reset();
                    m.history.reset();
                }
            }
            if (m.reference == null) m.runtime.missingInput();
            LkjPerformance.applyWindows(m.runtime, m.maintenance);
        }
        if (m.runtime != null)
            m.runtime.notices(
                    m.notices,
                    m.state.settings.get(LkjSettings.Field.CATEGORY).equals("1"),
                    RailwayClock.now());
        return m;
    }
}
