package cn.kycraft.kuayue.interlocking.cbi;

import cn.kycraft.kuayue.interlocking.cbi.CbiRuntimeEngine.ActiveRoute;
import cn.kycraft.kuayue.interlocking.cbi.CbiRuntimeEngine.BlockGateState;
import cn.kycraft.kuayue.interlocking.cbi.CbiRuntimeEngine.RoutePhase;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.StringTag;
import net.minecraft.nbt.Tag;

import java.util.Collection;
import java.util.Map;

/** Stored point and section ownership. The engine rechecks field proofs after reading these records. */
final class CbiRuntimeStateCodec {
    private CbiRuntimeStateCodec() {}

    static CompoundTag write(long tickCount, Map<String, Boolean> latchedControls,
                             Collection<ActiveRoute> activeRoutes, Collection<BlockGateState> blockGates) {
        var root = new CompoundTag();
        root.putLong("TickCount", tickCount);

        var latched = new CompoundTag();
        latchedControls.forEach(latched::putBoolean);
        root.put("Latched", latched);

        var routes = new ListTag();
        for (var ar : activeRoutes) {
            var rt = new CompoundTag();
            rt.putString("Id", ar.routeId);
            rt.putString("Phase", ar.phase.name());
            var locked = new ListTag();
            for (var s : ar.lockedSections) locked.add(StringTag.valueOf(s));
            rt.put("Locked", locked);
            rt.putBoolean("WasOpen", ar.wasOpen);
            rt.putBoolean("Intrusion", ar.intrusion);
            rt.putInt("Timer", ar.releaseTimerTicks);
            rt.putBoolean("Cancel", ar.cancelRequested);
            rt.putBoolean("Open", ar.signalCommandedOpen);
            rt.putBoolean("LampFailure", ar.lampFailure);
            rt.putBoolean("NeedsReopen", ar.needsReopen);
            rt.putBoolean("ApproachLocked", ar.approachLocked);
            rt.putBoolean("FirstReleased", ar.firstSectionReleased);
            rt.putBoolean("Entered", ar.enteredRoute);
            rt.putBoolean("PassageInvalid", ar.passageInvalid);
            rt.putString("Aspect", ar.commandedAspect == null ? "H" : ar.commandedAspect);
            rt.putLong("Started", ar.startedAtTick);
            routes.add(rt);
        }
        root.put("ActiveRoutes", routes);

        var gates = new ListTag();
        for (var bg : blockGates) {
            var gt = new CompoundTag();
            gt.putString("Id", bg.gateId);
            gt.putBoolean("Jsbj", bg.jsbj);
            gt.putBoolean("Fsbj", bg.fsbj);
            gates.add(gt);
        }
        root.put("BlockGates", gates);
        return root;
    }

    static void readControls(CompoundTag root, Map<String, Boolean> latchedControls) {
        latchedControls.clear();
        var latched = root.getCompound("Latched");
        for (String k : latched.getAllKeys()) latchedControls.put(k, latched.getBoolean(k));
    }

    static void readRoute(CompoundTag rt, ActiveRoute ar, int releaseDelay) {
        ar.phase = RoutePhase.valueOf(rt.getString("Phase"));
        ar.lockedSections.clear();
        for (var s : rt.getList("Locked", Tag.TAG_STRING)) ar.lockedSections.add(s.getAsString());
        // Restore lock ownership, never observations which span a sampling outage.
        ar.wasOpen = rt.getBoolean("WasOpen");
        ar.intrusion = rt.getBoolean("Intrusion");
        ar.releaseTimerTicks = rt.getInt("Timer") > 0 ? releaseDelay : 0;
        ar.cancelRequested = rt.getBoolean("Cancel");
        ar.signalCommandedOpen = rt.getBoolean("Open");
        ar.lampFailure = rt.getBoolean("LampFailure");
        ar.needsReopen = rt.getBoolean("NeedsReopen") || ar.lampFailure;
        ar.approachLocked = rt.getBoolean("ApproachLocked");
        ar.firstSectionReleased = rt.getBoolean("FirstReleased");
        ar.enteredRoute = rt.getBoolean("Entered");
        ar.passageInvalid = rt.getBoolean("PassageInvalid");
        ar.commandedAspect = rt.getString("Aspect");
    }

    static void readGates(CompoundTag root, Map<String, BlockGateState> blockGates) {
        for (var el : root.getList("BlockGates", Tag.TAG_COMPOUND)) {
            var gt = (CompoundTag) el;
            var bg = blockGates.get(gt.getString("Id"));
            if (bg == null) continue;
            bg.dropButtons();
            bg.jsbj = gt.getBoolean("Jsbj");
            bg.fsbj = gt.getBoolean("Fsbj");
        }
    }
}
