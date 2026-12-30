package cn.kycraft.kuayue.interlocking.design;

import cn.kycraft.kuayue.storage.RailwayNbt;

import cn.kycraft.kuayue.interlocking.design.StandardPorts.*;
import cn.kycraft.kuayue.interlocking.design.StationTelemetry.StationTelemetrySnapshot;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.*;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.saveddata.SavedData;
import java.util.UUID;

/** Counts for each control display, separate from interlocking, per physical contact. */
final class CbiSeals extends SavedData {
    private final CompoundTag desks = new CompoundTag();

    static CbiSeals get(ServerLevel level) {
        return level.getDataStorage().computeIfAbsent(
                new Factory<>(CbiSeals::new, CbiSeals::load), "kuayue_cbi_seals");
    }

    // The displayed password simulates a deliberate operation. It is not an access credential.
    static boolean correct(String code) { return "888".equals(code); }

    static String label(StandardPortId first, StandardPortId target, boolean down, StationTelemetrySnapshot snap) {
        var port = target == null ? first : target;
        String name = switch (port) {
            case SectionPort s -> snap.section(s.sectionId()).map(x -> x.name()).orElse("");
            case SignalPort s -> snap.signal(s.signalId()).map(x -> x.name()).orElse("");
            case ZonePort z -> snap.zone(z).map(x -> x.name()).orElse("");
            case BlockPort b -> snap.block(b.gateId()).map(x -> x.name()).orElse("");
            case PointPort p -> snap.point(p.forkId()).map(x -> x.name()).orElse("");
        };
        String action = switch (first.role()) {
            case QJA -> "区段故障解锁";
            case ZRA -> "人工解锁";
            case YA -> "引导";
            case YZSA -> "引导总锁";
            case FLA -> "确认完整到达、区间无车后复零";
            case ZFZA -> "总辅助";
            case JFA -> "接车辅助";
            case FFA -> "发车辅助";
            case SGA -> "事故复原";
            default -> first.role().name();
        };
        return name + " " + action + (first.role().maintained() ? down ? " 按下" : " 抬起" : "");
    }

    void record(UUID disk, UUID host, StandardPortId first, StandardPortId contact, String label) {
        String key = disk + "/" + host;
        var counters = desks.getCompound(key);
        String button = first.encode() + "/" + contact.encode();
        var row = counters.getCompound(button);
        row.putString("Label", label);
        row.putLong("Count", row.getLong("Count") + 1);
        counters.put(button, row);
        desks.put(key, counters);
        setDirty();
    }

    ListTag rows(UUID disk, UUID host) {
        var result = new ListTag();
        var counters = desks.getCompound(disk + "/" + host);
        counters.getAllKeys().stream().sorted().forEach(key -> {
            var row = counters.getCompound(key);
            result.add(StringTag.valueOf(row.getString("Label") + "    " + row.getLong("Count") + " 次"));
        });
        return result;
    }

    @Override public CompoundTag save(CompoundTag tag, HolderLookup.Provider registry) {
        RailwayNbt.stamp(tag);
        tag.put("Counters", desks.copy());
        return tag;
    }

    static CbiSeals load(CompoundTag tag, HolderLookup.Provider registry) {
        RailwayNbt.check(tag);
        var state = new CbiSeals();
        state.desks.merge(tag.getCompound("Counters"));
        return state;
    }
}
