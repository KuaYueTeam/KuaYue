package cn.kycraft.kuayue.overhead_line.wire;

import cn.kycraft.kuayue.KuaYue;
import cn.kycraft.lattice.content.line.LineNetwork;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.level.LevelEvent;
import net.neoforged.neoforge.event.tick.LevelTickEvent;

import java.util.function.Predicate;

/** Snow, insulating runners and mechanical scraping on physical contact spans. */
@EventBusSubscriber(modid = KuaYue.MODID)
public final class ContactIce {
    private ContactIce() {}

    static final int INTERVAL = 32;

    /** Clears just the exposed contact area replaced by a newly installed runner. */
    @SubscribeEvent
    public static void load(LevelEvent.Load event) {
        if (event.getLevel() instanceof ServerLevel level) bind(LineNetwork.get(level));
    }

    static void bind(LineNetwork net) {
        net.observe(change -> {
            for (var line : change.after()) {
                if (!line.type().equals(ContactLines.CARRIER) || line.attachments().isEmpty()) continue;
                var samples = net.data(line.id(), ContactLines.ICE);
                for (var part : samples.parts()) {
                    if (part.isEmpty()) continue;
                    for (int slot = 0; slot < part.size(); slot++) {
                        if (part.get(slot) == 0) continue;
                        var site = IceRoot.at(part, slot);
                        if (site != null && PhaseInsulator.at(line, site.distance()).isPresent()) part.set(slot, 0);
                    }
                }
            }
        });
    }

    /** Runs only the loaded contact spans due this game tick. */
    @SubscribeEvent
    public static void tick(LevelTickEvent.Post event) {
        if (!(event.getLevel() instanceof ServerLevel level) || !level.tickRateManager().runsNormally()) return;
        weather(LineNetwork.get(level), level.getGameTime(), level.isRaining(),
                point -> WireWeather.snowing(level, BlockPos.containing(point)));
    }

    static void weather(LineNetwork net, long time, boolean raining, Predicate<Vec3> snow) {
        net.forEachDue(ContactLines.ICE, time, part -> {
            if (!raining && part.isEmpty()) return;
            var line = net.line(part.line());
            int broken = part.flags();
            for (int slot = 0; slot < part.size(); slot++) {
                if ((broken & (1 << slot)) != 0) continue;
                var root = IceRoot.at(part, slot);
                if (root == null) continue;
                int period = 3 + Math.floorMod(root.seed(), 3);
                long phase = time / INTERVAL + (root.seed() >>> 8);
                if (phase % period != 0) continue;
                int grade = part.get(slot);
                if (raining && (line.attachments().isEmpty() || PhaseInsulator.at(line, root.distance()).isEmpty())
                        && snow.test(part.path().at(root.distance()))) {
                    if (grade < 3) part.set(slot, grade + 1);
                } else if (grade > 0 && phase % (2 * period) == 0) {
                    part.set(slot, grade - 1);
                }
            }
        });
    }

    /** Clears crossed roots in either direction. Returns their total pre-impact grade for arc probability. */
    public static int sweep(LineNetwork net, String reference, Vec3 from, Vec3 to) {
        var id = ContactLines.carrierId(reference);
        if (id == null || net.find(id).isEmpty()) return 0;
        var path = net.path(id);
        double radius = net.line(id).radius();
        double start = path.project(from.add(0, radius, 0));
        double end = path.project(to.add(0, radius, 0));
        if (Math.abs(end - start) < 1e-7) return 0;
        int[] severity = {0};
        net.data(id, ContactLines.ICE).visit(start, end, (part, slot) -> {
            if (!part.loaded()) return;
            int grade = part.get(slot);
            if (grade == 0) return;
            var site = IceRoot.at(part, slot);
            if (site == null || site.distance() < Math.min(start, end) || site.distance() > Math.max(start, end)) return;
            severity[0] += grade;
            part.set(slot, 0);
            part.signal(1 << slot);
        });
        return severity[0];
    }
}
