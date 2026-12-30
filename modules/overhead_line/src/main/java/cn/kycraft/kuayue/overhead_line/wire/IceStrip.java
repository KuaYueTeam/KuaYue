package cn.kycraft.kuayue.overhead_line.wire;

import cn.kycraft.lattice.content.line.LinePath;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.List;
import java.util.SplittableRandom;
import java.util.UUID;
import java.util.function.Predicate;

/** Deterministic growth sites on the part of one physical span inside one X/Z chunk. */
public record IceStrip(long chunk, List<Site> sites) {
    /** A slot in the packed word, its arc distance from the first anchor, and its world-space root. */
    public record Site(int slot, double distance, Vec3 point, long seed) {
        /** Reads the two-bit ice grade, including the high two bits of a signed word. */
        public int grade(int word) {
            return (word >>> (slot * 2)) & 3;
        }

        int withGrade(int word, int grade) {
            int shift = slot * 2;
            return (word & ~(3 << shift)) | (grade << shift);
        }
    }

    /** Creates the same sites from the carrier geometry on both sides of the connection. */
    public static IceStrip of(UUID span, LinePath path, LinePath.ChunkInterval range) {
        double step = (range.to() - range.from()) / 16;
        var sites = new ArrayList<Site>(16);
        long key = span.getMostSignificantBits() ^ Long.rotateLeft(span.getLeastSignificantBits(), 23) ^ range.chunk();
        for (int slot = 0; slot < 16; slot++) {
            var random = new SplittableRandom(key + 0x9e3779b97f4a7c15L * slot);
            // A short visit through a corner should average one root per metre, not sixteen.
            if (random.nextDouble() >= step) continue;
            double distance = range.from() + (slot + random.nextDouble(.1, .9)) * step;
            sites.add(new Site(slot, distance, path.at(distance), random.nextLong()));
        }
        return new IceStrip(range.chunk(), List.copyOf(sites));
    }

    // One weather step per 32 ticks. Stagger growth and thaw by site without per-root timers.
    int weather(int word, long step, Predicate<Site> snow) {
        for (var site : sites) {
            int period = 3 + Math.floorMod(site.seed(), 3);
            long phase = step + (site.seed() >>> 8);
            if (phase % period != 0) continue;
            int grade = site.grade(word);
            if (snow.test(site)) {
                if (grade < 3) word = site.withGrade(word, grade + 1);
            } else if (grade > 0 && phase % (2 * period) == 0) {
                word = site.withGrade(word, grade - 1);
            }
        }
        return word;
    }
}
